# Integração com aplicativos externos

Este guia explica como adaptar **qualquer app web seu** (por exemplo, hospedado no GitHub Pages, com Cloudflare e Firebase) para receber comandos do NFC Automations.

> **Todos os exemplos são implementações de referência.** Nenhum endpoint, rota ou Worker citado aqui existe nos seus apps até que você o crie. Troque nomes, domínios e coleções pelos reais.

Há dois mecanismos, que podem ser usados juntos:

1. **Rotas (abrir páginas)** — a ação *Abrir página de app web* abre uma URL como `https://voce.github.io/oficina/#/study/calculo-3`. Não exige servidor; o app web só precisa reagir à rota.
2. **Comandos (API)** — a ação *Executar comando de app web* faz uma requisição HTTPS autenticada para um endpoint seu (ex.: um Cloudflare Worker), que valida, executa e responde em JSON.

---

## 1. Cadastro no NFC Automations

**Integrações › Apps web personalizados › Novo**

| Campo | Exemplo |
|---|---|
| Nome | Oficina |
| URL base | `https://voce.github.io/oficina` |
| URL da API | `https://oficina-api.voce.workers.dev` |
| Abrir páginas | Preferir app instalado (PWA) |
| Credencial padrão | `oficina-api` (cadastrada em Integrações › Credenciais) |

Rotas (nome → caminho):

```
Hoje            /#/planner/today
Semana          /#/planner/week
Tarefas         /#/tasks
Hábitos         /#/habits
Cálculo 3       /#/study/calculo-3
Resmat          /#/study/resmat
Timer 45 min    /#/timer?duration=45
```

Comandos (no app, campo "Parâmetros: chave|Rótulo|padrão|tipo"):

```
Nome: Iniciar sessão de estudos
Método: POST
Endpoint: /automations/start-study
Parâmetros:
  subject|Matéria|calculo-3|text
  duration|Duração (min)|45|number
  source|Origem|nfc|text
Campos da resposta: sessao=session.id
```

Na automação, os parâmetros aparecem como campos normais (você não edita JSON). O corpo enviado é:

```json
{"subject":"calculo-3","duration":45,"source":"nfc"}
```

Cabeçalhos enviados pelo NFC Automations:

- `Authorization: Bearer <token>` (ou o cabeçalho da API Key), vindo da credencial — **somente por HTTPS** e, se configurado, só para os hosts permitidos;
- `Idempotency-Key: <id da execução>:<id da ação>` em métodos que alteram dados (POST/PATCH). É o mesmo valor em todas as tentativas;
- `X-NFC-Automations-Source: nfc | manual | schedule | …`.

Variáveis podem ser usadas nos valores: `${tag.name}`, `${date}`, `${datetime}`…

---

## 2. Rotas em aplicações JavaScript (sem framework)

Com GitHub Pages, o mais simples é usar **rotas com hash** (`#/…`): o servidor sempre entrega `index.html` e o JavaScript decide a tela.

```html
<!-- index.html -->
<div id="app"></div>
<script type="module">
  const routes = {
    "/planner/today": () => render("Planejamento de hoje"),
    "/tasks": () => render("Tarefas"),
    "/habits": () => render("Hábitos"),
    "/study/:subject": ({ subject }) => openStudy(subject),
    "/timer": (_p, query) => startTimer(Number(query.get("duration") || 25)),
  };

  function match(path) {
    for (const [pattern, handler] of Object.entries(routes)) {
      const names = [];
      const re = new RegExp("^" + pattern.replace(/:([^/]+)/g, (_, n) => (names.push(n), "([^/]+)")) + "$");
      const m = path.match(re);
      if (m) return { handler, params: Object.fromEntries(names.map((n, i) => [n, decodeURIComponent(m[i + 1])])) };
    }
    return null;
  }

  function router() {
    const raw = location.hash.slice(1) || "/planner/today";      // "#/timer?duration=45" → "/timer?duration=45"
    const [path, qs] = raw.split("?");
    const found = match(path);
    if (!found) return render("Página não encontrada");
    found.handler(found.params, new URLSearchParams(qs || ""));
  }

  window.addEventListener("hashchange", router);
  window.addEventListener("load", router);

  function render(t) { document.getElementById("app").textContent = t; }
  function openStudy(s) { render("Estudando " + s); }
  function startTimer(min) { render(`Timer de ${min} min`); }
</script>
```

Teste no navegador: `https://voce.github.io/oficina/#/timer?duration=45`.

## 3. React

Use `HashRouter` (funciona no GitHub Pages sem configuração de servidor):

```jsx
// main.jsx
import { HashRouter, Routes, Route, useParams, useSearchParams, Navigate } from "react-router-dom";

function Study() {
  const { subject } = useParams();
  return <h1>Estudando {subject}</h1>;
}

function Timer() {
  const [q] = useSearchParams();
  const minutes = Number(q.get("duration") ?? 25);
  // inicie o timer aqui (ex.: useEffect)
  return <h1>Timer de {minutes} min</h1>;
}

export default function App() {
  return (
    <HashRouter>
      <Routes>
        <Route path="/" element={<Navigate to="/planner/today" replace />} />
        <Route path="/planner/today" element={<h1>Hoje</h1>} />
        <Route path="/study/:subject" element={<Study />} />
        <Route path="/timer" element={<Timer />} />
        <Route path="*" element={<h1>Não encontrado</h1>} />
      </Routes>
    </HashRouter>
  );
}
```

## 4. SPA no GitHub Pages com rotas sem hash (opcional)

Se você preferir `/study/calculo-3` (sem `#`), o GitHub Pages devolve 404 para caminhos que não existem como arquivo. A solução de referência é um `404.html` que redireciona para `index.html` preservando o caminho:

```html
<!-- 404.html -->
<script>
  const base = "/oficina"; // nome do repositório
  const path = location.pathname.slice(base.length) + location.search + location.hash;
  location.replace(base + "/?redirect=" + encodeURIComponent(path));
</script>
```

```js
// no início do index.html, antes do roteador
const r = new URLSearchParams(location.search).get("redirect");
if (r) history.replaceState(null, "", "/oficina" + r);
```

Rotas com hash continuam sendo a opção mais robusta para links abertos por NFC.

### Abrir no PWA instalado

Com "Preferir app instalado (PWA)", o NFC Automations procura um app que trate a URL cujo pacote seja um **WebAPK** (criado pelo Chrome ao "Instalar app"). Se encontrar, abre nele; senão, abre no navegador — e o histórico diz qual foi usado. Para aumentar a chance, o `manifest.webmanifest` deve ter `scope` cobrindo as rotas:

```json
{ "name": "Oficina", "start_url": "/oficina/", "scope": "/oficina/", "display": "standalone" }
```

---

## 5. Comandos via Cloudflare Workers

Um Worker é uma API intermediária gratuita (dentro dos limites do plano free da Cloudflare, que podem mudar) que:

1. valida quem está chamando;
2. aplica idempotência;
3. grava no Firestore com credenciais **que ficam só no Worker** (nunca no APK);
4. responde JSON padronizado.

### Autenticação recomendada para o celular

Tokens de ID do Firebase expiram em 1 hora, o que não combina com uma tag NFC usada dias depois. Para o NFC Automations, use um **token de dispositivo**: uma string aleatória longa, cadastrada como credencial *Bearer* no app e guardada no Worker como *secret* (associada ao seu `uid` do Firebase). Para o seu app web (que tem login Firebase), valide o **ID token** normalmente. O Worker abaixo aceita os dois.

Gerar um token de dispositivo (no computador):

```bash
openssl rand -base64 48
npx wrangler secret put DEVICE_TOKENS   # cole: {"<token>": "<seu uid do Firebase>"}
npx wrangler secret put GCP_SA_KEY      # JSON da conta de serviço (só no Worker!)
```

### `wrangler.toml`

```toml
name = "oficina-api"
main = "src/index.js"
compatibility_date = "2026-01-01"

[vars]
FIREBASE_PROJECT_ID = "seu-projeto"
ALLOWED_ORIGIN = "https://voce.github.io"

[[kv_namespaces]]
binding = "IDEMPOTENCY"
id = "<id do namespace KV>"
```

### `src/index.js` (referência completa)

```js
import { createRemoteJWKSet, jwtVerify, importPKCS8, SignJWT } from "jose";

const JWKS = createRemoteJWKSet(
  new URL("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"),
);

// ---------- respostas padronizadas ----------
const json = (status, body, env) =>
  new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json",
      "Access-Control-Allow-Origin": env.ALLOWED_ORIGIN,
      "Access-Control-Allow-Headers": "Authorization, Content-Type, Idempotency-Key, X-NFC-Automations-Source",
    },
  });
const fail = (status, code, message, env) => json(status, { ok: false, error: { code, message } }, env);

// ---------- autenticação ----------
async function authenticate(request, env) {
  const auth = request.headers.get("Authorization") || "";
  if (!auth.startsWith("Bearer ")) return null;
  const token = auth.slice(7).trim();

  // 1) token de dispositivo (NFC Automations)
  const devices = JSON.parse(env.DEVICE_TOKENS || "{}");
  if (devices[token]) return { uid: devices[token], via: "device" };

  // 2) ID token do Firebase (app web)
  try {
    const { payload } = await jwtVerify(token, JWKS, {
      issuer: `https://securetoken.google.com/${env.FIREBASE_PROJECT_ID}`,
      audience: env.FIREBASE_PROJECT_ID,
    });
    return { uid: payload.sub, via: "firebase" };
  } catch {
    return null;
  }
}

// ---------- acesso ao Firestore (REST) com conta de serviço ----------
async function googleAccessToken(env) {
  const sa = JSON.parse(env.GCP_SA_KEY);
  const key = await importPKCS8(sa.private_key, "RS256");
  const now = Math.floor(Date.now() / 1000);
  const assertion = await new SignJWT({ scope: "https://www.googleapis.com/auth/datastore" })
    .setProtectedHeader({ alg: "RS256", typ: "JWT" })
    .setIssuer(sa.client_email).setAudience("https://oauth2.googleapis.com/token")
    .setIssuedAt(now).setExpirationTime(now + 3600).sign(key);
  const r = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }),
  });
  if (!r.ok) throw new Error("Falha ao obter token do Google");
  return (await r.json()).access_token;
}

const fsValue = (v) =>
  typeof v === "number" ? (Number.isInteger(v) ? { integerValue: String(v) } : { doubleValue: v })
  : typeof v === "boolean" ? { booleanValue: v }
  : v instanceof Date ? { timestampValue: v.toISOString() }
  : { stringValue: String(v) };

async function firestoreCreate(env, path, docId, data) {
  const token = await googleAccessToken(env);
  const url = `https://firestore.googleapis.com/v1/projects/${env.FIREBASE_PROJECT_ID}/databases/(default)/documents/${path}?documentId=${encodeURIComponent(docId)}`;
  const fields = Object.fromEntries(Object.entries(data).map(([k, v]) => [k, fsValue(v)]));
  const r = await fetch(url, {
    method: "POST",
    headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
    body: JSON.stringify({ fields }),
  });
  if (r.status === 409) return { duplicate: true };       // documento já existe (idempotência)
  if (!r.ok) throw new Error(`Firestore ${r.status}`);
  return { duplicate: false };
}

// ---------- validação ----------
const SUBJECTS = new Set(["calculo-3", "resmat", "mecsol-1"]);
function validateStartStudy(b) {
  if (!b || typeof b !== "object") return "Corpo JSON obrigatório";
  if (!SUBJECTS.has(b.subject)) return "subject inválido";
  const d = Number(b.duration);
  if (!Number.isInteger(d) || d < 5 || d > 240) return "duration deve ser inteiro entre 5 e 240";
  return null;
}

// ---------- rotas ----------
export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") return json(204, {}, env);
    const url = new URL(request.url);

    const user = await authenticate(request, env);
    if (!user) return fail(401, "unauthenticated", "Token ausente ou inválido", env);

    try {
      if (url.pathname === "/automations/start-study" && request.method === "POST") {
        let body;
        try { body = await request.json(); } catch { return fail(400, "bad_json", "JSON inválido", env); }
        const problem = validateStartStudy(body);
        if (problem) return fail(422, "invalid", problem, env);

        // Idempotência: a mesma chave (mesma execução/ação) nunca cria duas sessões.
        const idem = request.headers.get("Idempotency-Key");
        if (!idem || idem.length > 200) return fail(400, "idempotency_required", "Envie Idempotency-Key", env);
        const kvKey = `${user.uid}:${idem}`;
        const cached = await env.IDEMPOTENCY.get(kvKey);
        if (cached) return json(200, JSON.parse(cached), env);

        const sessionId = crypto.randomUUID();
        const res = await firestoreCreate(env, `users/${user.uid}/studySessions`, sessionId, {
          subject: body.subject,
          plannedMinutes: Number(body.duration),
          source: String(body.source || "api").slice(0, 20),
          startedAt: new Date(),
          idempotencyKey: idem,
        });
        const out = { ok: true, session: { id: sessionId, subject: body.subject, duplicate: res.duplicate } };
        await env.IDEMPOTENCY.put(kvKey, JSON.stringify(out), { expirationTtl: 60 * 60 * 24 * 7 });
        return json(201, out, env);
      }

      if (url.pathname === "/automations/habit" && request.method === "POST") {
        const body = await request.json().catch(() => null);
        if (!body?.habit) return fail(422, "invalid", "habit obrigatório", env);
        const day = new Date().toISOString().slice(0, 10);
        // ID determinístico: registrar o mesmo hábito duas vezes no dia não duplica.
        const res = await firestoreCreate(env, `users/${user.uid}/habitLogs`, `${body.habit}_${day}`, {
          habit: String(body.habit).slice(0, 60), day, at: new Date(),
        });
        return json(res.duplicate ? 200 : 201, { ok: true, duplicate: res.duplicate }, env);
      }

      return fail(404, "not_found", "Rota inexistente", env);
    } catch (e) {
      return fail(500, "internal", "Erro interno", env); // não exponha detalhes internos
    }
  },
};
```

### Respostas e erros

Formato sugerido:

```json
{ "ok": true, "session": { "id": "…", "subject": "calculo-3" } }
{ "ok": false, "error": { "code": "invalid", "message": "duration deve ser inteiro entre 5 e 240" } }
```

No NFC Automations:

- **2xx** → sucesso; campos extraídos com "Campos da resposta" (ex.: `sessao=session.id` → `${sessao}`).
- **401/403** → a ação falha com "revise a credencial"; use a condição *Resultado de requisição HTTP* para tratar.
- **409** → conflito (ex.: já registrado). Considere tratá-lo como sucesso no servidor quando for idempotente.
- **422/400** → dados inválidos.
- **429/5xx** → podem ser repetidos automaticamente **apenas** se você permitir explicitamente (e o servidor for idempotente).

---

## 6. Firebase Authentication e Cloud Firestore

### Regras de segurança (referência)

O Worker usa uma conta de serviço (que ignora regras), por isso **valide tudo no Worker**. Para o seu app web, que acessa o Firestore direto, mantenha regras restritivas:

```
rules_version = '2';
service cloud.firestore {
  match /databases/{db}/documents {
    match /users/{uid}/{document=**} {
      allow read: if request.auth != null && request.auth.uid == uid;
      allow create: if request.auth != null && request.auth.uid == uid
                    && request.resource.data.keys().hasOnly(['subject','plannedMinutes','source','startedAt','idempotencyKey','habit','day','at']);
      allow update, delete: if request.auth != null && request.auth.uid == uid;
    }
  }
}
```

### Integração direta (sem Worker)

Possível, mas não recomendada para tags NFC: exigiria embutir o SDK do Firebase no app e manter uma sessão do usuário (tokens que expiram). Se adotada no futuro (Fase 6):

- usar **somente** autenticação do usuário (nunca contas de serviço ou chaves administrativas no APK);
- confiar nas regras de segurança acima;
- gravar com IDs determinísticos ou campo de idempotência para não duplicar.

### Validação de tokens no seu próprio backend (Node, referência)

```js
import { initializeApp, applicationDefault } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
initializeApp({ credential: applicationDefault() });

export async function requireUser(req) {
  const h = req.headers.authorization || "";
  if (!h.startsWith("Bearer ")) throw Object.assign(new Error("unauthenticated"), { status: 401 });
  const decoded = await getAuth().verifyIdToken(h.slice(7), /* checkRevoked */ true);
  return decoded.uid;
}
```

---

## 7. Idempotência (resumo)

- O NFC Automations envia `Idempotency-Key` estável por execução + ação; retries reutilizam a mesma chave.
- O servidor guarda a resposta da primeira execução por um período (KV, Firestore, Redis) e devolve a mesma resposta para chaves repetidas.
- Para registros diários (hábitos), prefira IDs determinísticos (`habit_YYYY-MM-DD`).
- No app, requisições POST/PATCH não são repetidas automaticamente, a menos que você marque "Permitir repetir".

## 8. Checklist de segurança

- [ ] Somente HTTPS.
- [ ] Credencial com **hosts permitidos** preenchidos no NFC Automations.
- [ ] Segredos do servidor (conta de serviço, tokens de dispositivo) apenas no Worker (`wrangler secret`).
- [ ] Validação de tipo, faixa e operações permitidas em cada endpoint.
- [ ] CORS restrito ao domínio do seu app web (o app Android não usa CORS).
- [ ] Respostas de erro sem detalhes internos.
- [ ] Revogação: remova o token de `DEVICE_TOKENS` se o celular for perdido.
