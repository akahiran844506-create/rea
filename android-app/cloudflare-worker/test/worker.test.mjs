import assert from "node:assert/strict";
import test from "node:test";
import { handleRequest, convertOpenAiBodyToGemini } from "../src/index.js";

function streamFromStrings(chunks) {
  const encoder = new TextEncoder();
  return new ReadableStream({
    start(controller) {
      for (const chunk of chunks) {
        controller.enqueue(encoder.encode(chunk));
      }
      controller.close();
    },
  });
}

test("rejects missing client token secret or invalid bearer token", async () => {
  const noSecretRes = await handleRequest(
    new Request("https://worker.example.dev/health", {
      headers: { Authorization: "Bearer anything" },
    }),
    {},
  );
  assert.equal(noSecretRes.status, 500);

  const badAuthRes = await handleRequest(
    new Request("https://worker.example.dev/health", {
      headers: { Authorization: "Bearer wrong-token" },
    }),
    { REA_CLIENT_TOKEN: "expected-secret" },
  );
  assert.equal(badAuthRes.status, 401);
});

test("health returns configured providers without leaking secret values", async () => {
  const res = await handleRequest(
    new Request("https://worker.example.dev/health", {
      headers: { Authorization: "Bearer client-secret-123" },
    }),
    {
      REA_CLIENT_TOKEN: "client-secret-123",
      GEMINI_API_KEY: "AIzaSecretValue",
      GROQ_API_KEY: "gsk_SecretValue",
    },
  );
  assert.equal(res.status, 200);
  const text = await res.text();
  assert.equal(text.includes("AIzaSecretValue"), false);
  assert.equal(text.includes("gsk_SecretValue"), false);
  const body = JSON.parse(text);
  assert.equal(body.ok, true);
  assert.deepEqual(body.configuredProviders, ["gemini", "groq"]);
});

test("translates Gemini multimodal and tool request and filters thought parts cleanly", async () => {
  const geminiReq = convertOpenAiBodyToGemini({
    reasoning_effort: "low",
    messages: [
      { role: "system", content: "Be concise." },
      {
        role: "user",
        content: [
          { type: "text", text: "What is in this photo?" },
          { type: "image_url", image_url: { url: "data:image/jpeg;base64,AQI=" } },
        ],
      },
    ],
    tools: [
      {
        type: "function",
        function: {
          name: "web_search",
          description: "Search web",
          parameters: { type: "object", properties: { query: { type: "string" } }, required: ["query"] },
        },
      },
    ],
  });
  assert.equal(geminiReq.generationConfig.thinkingConfig.includeThoughts, false);
  assert.equal(geminiReq.generationConfig.thinkingConfig.thinkingLevel, "low");
  assert.equal(geminiReq.contents[0].parts[1].inlineData.mimeType, "image/jpeg");
  assert.equal(geminiReq.tools[0].functionDeclarations[0].name, "web_search");

  let capturedHeaders = null;
  let capturedUrl = "";
  const mockFetch = async (url, init) => {
    capturedUrl = String(url);
    capturedHeaders = init.headers;
    return new Response(
      streamFromStrings([
        `data: ${JSON.stringify({ candidates: [{ content: { parts: [{ thought: true, text: "secret chain" }] } }] })}\n\n`,
        `data: ${JSON.stringify({ candidates: [{ content: { parts: [{ text: "Visible hello" }] }, finishReason: "STOP" }] })}\n\n`,
      ]),
      { status: 200, headers: { "Content-Type": "text/event-stream" } },
    );
  };

  const res = await handleRequest(
    new Request("https://worker.example.dev/v1/chat", {
      method: "POST",
      headers: {
        Authorization: "Bearer client-token",
        "X-REA-Provider": "gemini",
        "X-REA-Model": "gemini-3.8-flash",
      },
      body: JSON.stringify({
        messages: [{ role: "user", content: "Hi" }],
      }),
    }),
    { REA_CLIENT_TOKEN: "client-token", GEMINI_API_KEY: "AIzaHiddenKey" },
    mockFetch,
  );

  assert.equal(res.status, 200);
  assert.ok(capturedUrl.includes("gemini-3.8-flash:streamGenerateContent?alt=sse"));
  assert.equal(capturedHeaders["x-goog-api-key"], "AIzaHiddenKey");
  const sseText = await res.text();
  assert.equal(sseText.includes("secret chain"), false);
  assert.ok(sseText.includes("Visible hello"));
  assert.ok(sseText.includes("[DONE]"));
});

test("redacts upstream API secret when upstream returns an error", async () => {
  const secret = "gsk_very_secret_upstream_key";
  const res = await handleRequest(
    new Request("https://worker.example.dev/v1/chat", {
      method: "POST",
      headers: {
        Authorization: "Bearer client-token",
        "X-REA-Provider": "groq",
      },
      body: JSON.stringify({ messages: [{ role: "user", content: "Hello" }] }),
    }),
    { REA_CLIENT_TOKEN: "client-token", GROQ_API_KEY: secret },
    async () => new Response(`Invalid API key ${secret}`, { status: 401 }),
  );
  assert.equal(res.status, 401);
  const body = await res.text();
  assert.equal(body.includes(secret), false);
  assert.ok(body.includes("[REDACTED]"));
});
