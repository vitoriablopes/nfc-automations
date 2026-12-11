# Roadmap

## Concluído nesta versão (Fases 1–3 e parte da 4)

- Fase 1 — Fundação e NFC: projeto, navegação, design system, banco, leitura, gravação NDEF, cadastro de tags, identificação de tags próprias, despacho NFC, histórico.
- Fase 2 — Motor: modelo de fluxo, editor em cartões com arrastar e soltar, associação de tags, execução manual e por NFC, variáveis, erros, cancelamento, debounce.
- Fase 3 — Integrações: apps, Deep Links, páginas de apps web, Intents, volume, Não Perturbe, temporizadores, notificações, HTTP, Spotify, apps web personalizados.
- Fase 4 (parcial): condições, ramificações, repetições, variáveis persistentes, subautomações, paralelo controlado, modelos, importação/exportação.
- Fase 6 (parcial): atalhos na tela inicial, gatilho por horário, término de temporizador/automação, backup.

## Próximas etapas

1. **Validação física** dos cenários A–J (TESTING.md) e correções.
2. **Assinatura fixa** do APK (secrets no GitHub) — necessária para atualizar por cima e para o Spotify.
3. **Fase 4 — Editor de fluxograma**: canvas com zoom/pan, nós e conexões, validação visual, destaque de caminhos de sucesso/falha; conversão simples ↔ avançado (a árvore atual converte sem perda; grafos arbitrários exigirão um modelo `FlowGraph`).
4. **Fase 5 — Automação de interfaces** (AccessibilityService opcional): seletores por texto/ID/descrição/classe, espera por elementos, cliques/gestos, restrição por app, parada imediata, nunca em telas de senha/permissão; inspetor de elementos antes do gravador.
5. **Fase 6 — Expansão**: widget de tela inicial, gatilhos Bluetooth/Wi-Fi/carregamento/bateria/notificações/geofence/boot, comando externo autenticado via backend, sincronização opcional com Firebase (sem segredos), busca no Spotify (Web API + PKCE), traduções.
6. **Fase 7 — Consolidação**: testes instrumentados (Room/migrações, Compose UI), revisão de acessibilidade da interface, otimização (R8), testes em Android 10–16.
