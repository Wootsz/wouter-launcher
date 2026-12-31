// Stand-ins for the servers the launcher talks to, for a test build in the emulator:
//   npm run build -- --test, then: node test/server.mjs
// /notes/ goes to the notes app on this computer (npm run dev in cv-website), /updates/ serves
// build/dist-test, and /v1/messages answers like Claude, without costing anything.
import http from 'node:http';
import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const updates = fileURLToPath(new URL('../build/dist-test/', import.meta.url));
const wait = ms => new Promise(r => setTimeout(r, ms));

async function claude(req, res, body) {
  const { messages, system, model } = JSON.parse(body), last = messages.at(-1).content;
  const refuse = (status, message) => { res.writeHead(status, { 'Content-Type': 'application/json' }); res.end(JSON.stringify({ type: 'error', error: { type: 'x', message } })); };
  if (req.headers['x-api-key'] !== 'sk-ant-test') return refuse(401, 'invalid x-api-key');
  if (last === 'error') return refuse(400, 'Your credit balance is too low');
  // Earlier answers must come back exactly as they were sent.
  for (const m of messages.filter(m => m.role === 'assistant')) {
    const thinking = m.content.filter(b => b.type === 'thinking');
    if (thinking.some(b => b.signature !== 'sig-1sig-2' || b.thinking !== '')) return refuse(400, 'Invalid `signature` in `thinking` block');
  }
  res.writeHead(200, { 'Content-Type': 'text/event-stream' });
  const send = data => res.write(`event: ${data.type}\ndata: ${JSON.stringify(data)}\n\n`);
  send({ type: 'message_start', message: { id: 'msg_1', type: 'message', role: 'assistant', content: [], model } });
  send({ type: 'content_block_start', index: 0, content_block: { type: 'thinking', thinking: '', signature: '' } });
  send({ type: 'ping' });
  await wait(500);
  for (const signature of ['sig-1', 'sig-2']) send({ type: 'content_block_delta', index: 0, delta: { type: 'signature_delta', signature } });
  send({ type: 'content_block_stop', index: 0 });
  send({ type: 'content_block_start', index: 1, content_block: { type: 'text', text: '' } });
  const text = `## Answer ${messages.length}\nYou said **${last}**. Some *points*:\n- first, with \`code\`\n- second: é ☑\n\n` + 'More text to scroll through, word by word. '.repeat(last === 'long' ? 200 : 3);
  for (let i = 0; i < text.length && !res.destroyed; i += 6) {
    send({ type: 'content_block_delta', index: 1, delta: { type: 'text_delta', text: text.slice(i, i + 6) } });
    await wait(12);
    if (last === 'drop' && i > 60) return res.destroy();
  }
  send({ type: 'content_block_stop', index: 1 });
  send({ type: 'message_delta', delta: { stop_reason: last === 'refuse' ? 'refusal' : 'end_turn' }, usage: { output_tokens: 12 } });
  send({ type: 'message_stop' });
  res.end();
  if (!system) console.error('No system prompt');
}

http.createServer((req, res) => {
  const chunks = [];
  req.on('data', c => chunks.push(c)).on('end', async () => {
    const body = Buffer.concat(chunks), { pathname } = new URL(req.url, 'http://x');
    console.log(req.method, req.url);
    if (pathname === '/v1/messages') return claude(req, res, body);
    // Like claude.ai: "Ask" turns /new into a conversation, without loading a page.
    if (pathname.startsWith('/site/')) {
      res.writeHead(200, { 'Content-Type': 'text/html' });
      return res.end(`<meta name=viewport content="width=device-width"><body style="font:20px sans-serif;color:#888"><p id=p></p>
        <button style="font-size:30px" onclick="history.pushState(0,'','/site/chat/1234');show()">Ask</button><p>loaded ${Date.now() % 1e6}</p>
        <script>const show = () => p.textContent = 'At ' + location.pathname; show();
        // Busy, as a real site can be: to see whether it stops when it is out of view.
        let n = 0; setInterval(() => { const t = performance.now(); while (performance.now() - t < 5); n++; }, 50)</script>`);
    }
    if (pathname.startsWith('/updates/')) {
      const file = join(updates, pathname.slice(9).replace(/[^\w.-]/g, ''));
      res.writeHead(existsSync(file) ? 200 : 404);
      return res.end(existsSync(file) ? readFileSync(file) : '');
    }
    const answer = await fetch((process.env.NOTES || 'http://127.0.0.1:8787') + req.url, { method: req.method, redirect: 'manual', body: body.length ? body : undefined,
      headers: { Authorization: req.headers.authorization || '', 'Content-Type': 'application/json' } }).catch(() => null);
    res.writeHead(answer?.status || 502, { 'Content-Type': answer?.headers.get('content-type') || 'text/plain' });
    res.end(Buffer.from(await answer?.arrayBuffer() || ''));
  });
}).listen(8799, '127.0.0.1', () => console.log('Listening on 8799'));
