const MAX_BODY_BYTES = 5 * 1024 * 1024;

const PROVIDER_DEFAULTS = {
  gemini: {
    baseUrl: "https://generativelanguage.googleapis.com",
    defaultModel: "gemini-3.8-flash",
  },
  groq: {
    baseUrl: "https://api.groq.com/openai/v1",
    defaultModel: "llama-3.3-70b-versatile",
  },
  openrouter: {
    baseUrl: "https://openrouter.ai/api/v1",
    defaultModel: "openrouter/free",
  },
  custom: {
    baseUrl: "",
    defaultModel: "llama-3.3-70b",
  },
};

function timingSafeEqualString(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  const encoder = new TextEncoder();
  const aBytes = encoder.encode(a);
  const bBytes = encoder.encode(b);
  const maxLen = Math.max(aBytes.length, bBytes.length);
  let diff = aBytes.length ^ bBytes.length;
  for (let i = 0; i < maxLen; i += 1) {
    const ab = i < aBytes.length ? aBytes[i] : 0;
    const bb = i < bBytes.length ? bBytes[i] : 0;
    diff |= ab ^ bb;
  }
  return diff === 0;
}

function jsonResponse(payload, status = 200) {
  return new Response(JSON.stringify(payload), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
    },
  });
}

function redactSecret(text, secret) {
  if (!text) return "";
  if (!secret || typeof secret !== "string" || secret.length === 0) return text;
  return text.split(secret).join("[REDACTED]");
}

function verifyClientAuth(request, env) {
  const expectedToken = typeof env?.REA_CLIENT_TOKEN === "string" ? env.REA_CLIENT_TOKEN.trim() : "";
  if (!expectedToken) {
    return {
      ok: false,
      response: jsonResponse(
        { error: "Proxy misconfigured: REA_CLIENT_TOKEN secret is not set." },
        500,
      ),
    };
  }
  const authHeader = request.headers.get("Authorization") || "";
  const prefix = "Bearer ";
  if (!authHeader.startsWith(prefix)) {
    return {
      ok: false,
      response: jsonResponse({ error: "Missing Bearer authorization token." }, 401),
    };
  }
  const presented = authHeader.slice(prefix.length).trim();
  if (!timingSafeEqualString(presented, expectedToken)) {
    return {
      ok: false,
      response: jsonResponse({ error: "Invalid proxy client token." }, 401),
    };
  }
  return { ok: true };
}

function parseDataUrl(dataUrl) {
  if (typeof dataUrl !== "string" || !dataUrl.startsWith("data:")) return null;
  const commaIdx = dataUrl.indexOf(",");
  if (commaIdx < 0) return null;
  const header = dataUrl.slice(5, commaIdx);
  const base64Data = dataUrl.slice(commaIdx + 1);
  const semiIdx = header.indexOf(";");
  const mimeType = (semiIdx >= 0 ? header.slice(0, semiIdx) : header) || "application/octet-stream";
  if (!header.includes(";base64") || !base64Data) return null;
  return { mimeType, data: base64Data };
}

function safeParseJson(raw, fallback) {
  try {
    return JSON.parse(raw);
  } catch {
    return fallback;
  }
}

function toGeminiPartsFromOpenAiContent(content) {
  if (typeof content === "string") {
    return content ? [{ text: content }] : [];
  }
  if (!Array.isArray(content)) return [];
  const parts = [];
  for (const item of content) {
    if (!item || typeof item !== "object") continue;
    if (item.type === "text" && typeof item.text === "string" && item.text.length > 0) {
      parts.push({ text: item.text });
    } else if (item.type === "image_url" && item.image_url?.url) {
      const parsed = parseDataUrl(item.image_url.url);
      if (parsed) {
        parts.push({ inlineData: { mimeType: parsed.mimeType, data: parsed.data } });
      }
    } else if (item.type === "file" && item.file?.file_data) {
      const parsed = parseDataUrl(item.file.file_data);
      if (parsed) {
        parts.push({ inlineData: { mimeType: parsed.mimeType, data: parsed.data } });
      }
    }
  }
  return parts;
}

export function convertOpenAiBodyToGemini(body) {
  const systemTexts = [];
  const contents = [];
  const inputMessages = Array.isArray(body?.messages) ? body.messages : [];

  for (const msg of inputMessages) {
    if (!msg || typeof msg !== "object") continue;
    if (msg.role === "system") {
      if (typeof msg.content === "string" && msg.content.trim()) {
        systemTexts.push(msg.content.trim());
      }
      continue;
    }
    if (msg.role === "tool") {
      const responsePayload = safeParseJson(msg.content, { result: String(msg.content || "") });
      const wrapped =
        responsePayload && typeof responsePayload === "object" && !Array.isArray(responsePayload)
          ? responsePayload
          : { result: responsePayload };
      const fnRespPart = {
        functionResponse: {
          name: msg.name || "tool",
          response: wrapped,
        },
      };
      if (msg.tool_call_id) {
        fnRespPart.functionResponse.id = msg.tool_call_id;
      }
      contents.push({ role: "user", parts: [fnRespPart] });
      continue;
    }

    const role = msg.role === "assistant" ? "model" : "user";
    const parts = toGeminiPartsFromOpenAiContent(msg.content);
    if (role === "model" && Array.isArray(msg.tool_calls)) {
      for (const tc of msg.tool_calls) {
        if (!tc?.function?.name) continue;
        const fnPart = {
          functionCall: {
            name: tc.function.name,
            args: safeParseJson(tc.function.arguments || "{}", {}),
          },
        };
        if (tc.id) fnPart.functionCall.id = tc.id;
        parts.push(fnPart);
      }
    }
    if (parts.length > 0) {
      contents.push({ role, parts });
    }
  }

  const thinkingLevel = body?.reasoning_effort === "low" ? "low" : "medium";
  const geminiReq = {
    contents,
    generationConfig: {
      temperature: typeof body?.temperature === "number" ? body.temperature : 0.7,
      thinkingConfig: {
        includeThoughts: false,
        thinkingLevel,
      },
    },
  };

  if (systemTexts.length > 0) {
    geminiReq.systemInstruction = {
      parts: [{ text: systemTexts.join("\n\n") }],
    };
  }

  if (Array.isArray(body?.tools) && body.tools.length > 0) {
    const declarations = body.tools
      .filter((t) => t?.type === "function" && t.function?.name)
      .map((t) => ({
        name: t.function.name,
        description: t.function.description || "",
        parametersJsonSchema: t.function.parameters || { type: "object", properties: {} },
      }));
    if (declarations.length > 0) {
      geminiReq.tools = [{ functionDeclarations: declarations }];
    }
  }

  return geminiReq;
}

function createGeminiToOpenAiSseStream(upstreamBody, modelId, apiKeyToRedact) {
  const decoder = new TextDecoder();
  const encoder = new TextEncoder();
  let lineBuffer = "";
  let eventDataLines = [];
  let toolIndex = 0;

  function formatOpenAiChunk(deltaObj, finishReason = null) {
    const payload = {
      model: modelId,
      choices: [
        {
          index: 0,
          delta: deltaObj,
          finish_reason: finishReason,
        },
      ],
    };
    return encoder.encode(`data: ${JSON.stringify(payload)}\n\n`);
  }

  function flushEvent(controller) {
    if (eventDataLines.length === 0) return;
    const raw = eventDataLines.join("\n").trim();
    eventDataLines = [];
    if (!raw || raw === "[DONE]") return;
    const parsed = safeParseJson(raw, null);
    if (!parsed || typeof parsed !== "object") return;

    if (parsed.error) {
      const safeErr = {
        error: {
          code: parsed.error.code || 500,
          message: redactSecret(parsed.error.message || "Upstream error", apiKeyToRedact),
        },
      };
      controller.enqueue(encoder.encode(`data: ${JSON.stringify(safeErr)}\n\n`));
      return;
    }

    const candidate = Array.isArray(parsed.candidates) ? parsed.candidates[0] : null;
    if (!candidate) return;
    const parts = candidate.content?.parts;
    if (Array.isArray(parts)) {
      for (const part of parts) {
        if (!part || part.thought === true) continue;
        if (part.functionCall?.name) {
          const id = part.functionCall.id || `gemini_call_${toolIndex}`;
          const args = JSON.stringify(part.functionCall.args || {});
          controller.enqueue(
            formatOpenAiChunk({
              tool_calls: [
                {
                  index: toolIndex,
                  id,
                  type: "function",
                  function: {
                    name: part.functionCall.name,
                    arguments: args,
                  },
                },
              ],
            }),
          );
          toolIndex += 1;
          continue;
        }
        if (typeof part.text === "string" && part.text.length > 0) {
          controller.enqueue(formatOpenAiChunk({ content: part.text }));
        }
      }
    }
    if (candidate.finishReason) {
      controller.enqueue(formatOpenAiChunk({}, "stop"));
    }
  }

  return upstreamBody.pipeThrough(
    new TransformStream({
      transform(chunk, controller) {
        lineBuffer += decoder.decode(chunk, { stream: true });
        const lines = lineBuffer.split(/\r?\n/);
        lineBuffer = lines.pop() ?? "";
        for (const line of lines) {
          if (line === "") {
            flushEvent(controller);
          } else if (line.startsWith("data:")) {
            const rest = line.slice(5);
            eventDataLines.push(rest.startsWith(" ") ? rest.slice(1) : rest);
          }
        }
      },
      flush(controller) {
        if (lineBuffer.startsWith("data:")) {
          const rest = lineBuffer.slice(5);
          eventDataLines.push(rest.startsWith(" ") ? rest.slice(1) : rest);
        }
        flushEvent(controller);
        controller.enqueue(encoder.encode("data: [DONE]\n\n"));
      },
    }),
  );
}

async function handleChat(request, env, fetchFn) {
  let rawText;
  try {
    const contentLength = Number(request.headers.get("Content-Length") || "0");
    if (contentLength > MAX_BODY_BYTES) {
      return jsonResponse({ error: "Request body exceeds proxy memory limit." }, 413);
    }
    rawText = await request.text();
    if (new TextEncoder().encode(rawText).length > MAX_BODY_BYTES) {
      return jsonResponse({ error: "Request body exceeds proxy memory limit." }, 413);
    }
  } catch {
    return jsonResponse({ error: "Failed to read request body." }, 400);
  }

  const body = safeParseJson(rawText, null);
  if (!body || !Array.isArray(body.messages)) {
    return jsonResponse({ error: "Request body must be JSON containing a messages array." }, 400);
  }

  const providerId = (request.headers.get("X-REA-Provider") || "gemini").trim().toLowerCase();
  const providerMeta = PROVIDER_DEFAULTS[providerId];
  if (!providerMeta) {
    return jsonResponse({ error: `Unsupported provider: ${providerId}` }, 400);
  }

  const modelId = (request.headers.get("X-REA-Model") || body.model || providerMeta.defaultModel).trim();

  if (providerId === "gemini") {
    const apiKey = typeof env?.GEMINI_API_KEY === "string" ? env.GEMINI_API_KEY.trim() : "";
    if (!apiKey) {
      return jsonResponse({ error: "GEMINI_API_KEY secret is not configured on Worker." }, 500);
    }
    const targetUrl =
      `${providerMeta.baseUrl}/v1beta/models/${encodeURIComponent(modelId)}:streamGenerateContent?alt=sse`;
    const geminiPayload = convertOpenAiBodyToGemini(body);
    const upstream = await fetchFn(targetUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "Accept": "text/event-stream",
        "x-goog-api-key": apiKey,
      },
      body: JSON.stringify(geminiPayload),
    });

    if (!upstream.ok) {
      const errText = redactSecret((await upstream.text()).slice(0, 220), apiKey);
      return jsonResponse(
        { error: errText || `Gemini upstream returned HTTP ${upstream.status}` },
        upstream.status,
      );
    }
    if (!upstream.body) {
      return jsonResponse({ error: "Empty upstream stream from Gemini." }, 502);
    }

    const translated = createGeminiToOpenAiSseStream(upstream.body, modelId, apiKey);
    return new Response(translated, {
      status: 200,
      headers: {
        "Content-Type": "text/event-stream; charset=utf-8",
        "Cache-Control": "no-cache",
      },
    });
  }

  let baseUrl = providerMeta.baseUrl;
  let apiKey = "";
  if (providerId === "groq") {
    apiKey = typeof env?.GROQ_API_KEY === "string" ? env.GROQ_API_KEY.trim() : "";
  } else if (providerId === "openrouter") {
    apiKey = typeof env?.OPENROUTER_API_KEY === "string" ? env.OPENROUTER_API_KEY.trim() : "";
  } else if (providerId === "custom") {
    baseUrl = (typeof env?.CUSTOM_LLM_BASE_URL === "string" ? env.CUSTOM_LLM_BASE_URL : "").trim().replace(/\/+$/, "");
    apiKey = typeof env?.CUSTOM_LLM_API_KEY === "string" ? env.CUSTOM_LLM_API_KEY.trim() : "";
    if (!baseUrl.startsWith("https://")) {
      return jsonResponse({ error: "CUSTOM_LLM_BASE_URL must be a valid HTTPS URL." }, 500);
    }
  }

  if (!apiKey && providerId !== "custom") {
    return jsonResponse({ error: `API key secret for provider '${providerId}' is not configured on Worker.` }, 500);
  }

  const upstreamHeaders = {
    "Content-Type": "application/json",
    "Accept": "text/event-stream",
  };
  if (apiKey) {
    upstreamHeaders.Authorization = `Bearer ${apiKey}`;
  }
  if (providerId === "openrouter") {
    upstreamHeaders["HTTP-Referer"] = "https://github.com/akahiran844506-create/rea";
    upstreamHeaders["X-Title"] = "REA Android Proxy";
  }

  const upstreamBody = JSON.stringify({ ...body, model: modelId, stream: true });
  const upstream = await fetchFn(`${baseUrl}/chat/completions`, {
    method: "POST",
    headers: upstreamHeaders,
    body: upstreamBody,
  });

  if (!upstream.ok) {
    const errText = redactSecret((await upstream.text()).slice(0, 220), apiKey);
    return jsonResponse(
      { error: errText || `${providerId} upstream returned HTTP ${upstream.status}` },
      upstream.status,
    );
  }

  return new Response(upstream.body, {
    status: 200,
    headers: {
      "Content-Type": "text/event-stream; charset=utf-8",
      "Cache-Control": "no-cache",
    },
  });
}

export async function handleRequest(request, env, fetchFn = fetch) {
  const url = new URL(request.url);
  if (request.method === "OPTIONS") {
    return new Response(null, {
      status: 204,
      headers: {
        "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
        "Access-Control-Allow-Headers": "Authorization, Content-Type, X-REA-Provider, X-REA-Model, X-REA-Proxy-Platform",
      },
    });
  }

  const auth = verifyClientAuth(request, env);
  if (!auth.ok) return auth.response;

  if (request.method === "GET" && url.pathname === "/health") {
    const configuredProviders = [];
    if (env?.GEMINI_API_KEY) configuredProviders.push("gemini");
    if (env?.GROQ_API_KEY) configuredProviders.push("groq");
    if (env?.OPENROUTER_API_KEY) configuredProviders.push("openrouter");
    if (env?.CUSTOM_LLM_BASE_URL) configuredProviders.push("custom");
    return jsonResponse({
      ok: true,
      service: "rea-agent-proxy",
      configuredProviders,
    });
  }

  if (request.method === "POST" && url.pathname === "/v1/chat") {
    return handleChat(request, env, fetchFn);
  }

  return jsonResponse({ error: "Not found" }, 404);
}

export default {
  async fetch(request, env) {
    return handleRequest(request, env, fetch);
  },
};
