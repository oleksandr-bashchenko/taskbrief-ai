export default {
  async fetch(request, env) {
    if (request.method !== "POST") {
      return json({ error: "Method not allowed" }, 405);
    }

    let body;
    try {
      body = await request.json();
    } catch {
      return json({ error: "Invalid JSON" }, 400);
    }

    const input = String(body.input || "").trim();
    const outputType = String(body.outputType || "TechSpec");

    if (!input) {
      return json({ error: "Input is required" }, 400);
    }

    const prompt = buildPrompt(input, outputType);

    const response = await fetch("https://api.openai.com/v1/responses", {
      method: "POST",
      headers: {
        "Authorization": `Bearer ${env.OPENAI_API_KEY}`,
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        model: env.OPENAI_MODEL || "gpt-5-mini",
        input: prompt
      })
    });

    if (!response.ok) {
      const text = await response.text();
      return json({ error: "AI request failed", details: text }, 502);
    }

    const data = await response.json();
    const text = extractText(data);

    return json({ result: text });
  }
};

function buildPrompt(input, outputType) {
  return `
Ти продуктово-технічний аналітик. Перетвори сирий опис користувача у структурований результат.

Формат результату: ${outputType}

Вхідний опис:
${input}

Вимоги:
- пиши українською;
- не вигадуй факти, якщо даних немає;
- якщо бракує деталей, додай блок "Уточнюючі питання";
- результат має бути корисний для передачі розробнику.
`;
}

function extractText(data) {
  if (typeof data.output_text === "string") {
    return data.output_text;
  }

  const chunks = [];
  for (const item of data.output || []) {
    for (const content of item.content || []) {
      if (content.type === "output_text" && content.text) {
        chunks.push(content.text);
      }
    }
  }

  return chunks.join("\n").trim();
}

function json(payload, status = 200) {
  return new Response(JSON.stringify(payload), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Access-Control-Allow-Origin": "*"
    }
  });
}
