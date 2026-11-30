# Memória curada — Monitor de Logs & Contexto para IA

Conhecimento persistente para evitar decisões equivocadas e erros recorrentes.
Consulta por assunto, sob demanda. Curadoria: skill `domain-learning`; somente
o orquestrador edita. Máximo: 15 registros ativos, 120 palavras por registro,
250 linhas. Não é diário, catálogo de versões, lista de pendências ou contrato.

## Índice
| ID | Assunto | Categoria |
| --- | --- | --- |
| DL-001 | Dependência Flyway/H2 inexistente no BOM adotado | Integração |
| DL-002 | Tailwind: plano de paths diferente da implementação integrada | Integração |
| DL-003 | Materializar CSRF antes de renderizar página extensa | Integração |
| DL-004 | Referrer-Policy e Origin de formulários no Chromium | Integração |
| DL-005 | Listener de reconfiguração Log4j2 pode reentrar | Integração |

## DL-005 — Troca de configuração versus atualização dos loggers
- **Contexto:** captura programática Log4j2 que precisa sobreviver a reconfiguração.
- **Aprendizado/ação:** `LoggerContext.updateLoggers()` também publica PROPERTY_CONFIG
  sem trocar Configuration. Reinstalar incondicionalmente no listener pode reentrar
  indefinidamente; comparar identidade da configuração antes de anexar/atualizar e
  retirar listener no close. Não presumir que todo evento significa configuração nova.
- **Evidência:** `Log4j2Capture.reattach`, `Log4j2CaptureTest` e fork
  `Log4j2ProviderProcessTest`; execução integrada no handoff 02d.
- **Validade:** API Log4j2 2.x adotada; reavaliar ao trocar backend/lifecycle.

Os registros iniciais abaixo vêm de arquivos inspecionados e do handoff M1;
resultados de execução são reportados naquela sessão, não reexecutados nesta.
Ainda não há aprendizado de domínio obtido por uso real do pipeline de logs.

## DL-001 — Não adicionar módulo H2 do Flyway por analogia
- **Contexto:** setup com Spring Boot 3.5.16, Flyway 11.7.2 e H2 2.3.232.
- **Aprendizado/ação:** adicionar `flyway-database-h2` sem versão foi rejeitado
  pelo Maven: esse artefato não é gerenciado pelo BOM adotado; o suporte necessário
  já está em `flyway-core`. Não repetir a tentativa supondo que todos os bancos
  exigem um módulo Flyway separado; consultar BOM/suporte efetivos antes de alterar
  dependências. Não desativar migrações como contorno.
- **Evidência:** `docs/handoff/01-setup.md`, seção Versões e fontes consultadas;
  `pom.xml` usa `flyway-core` e H2; handoff reporta teste de migração bem-sucedido.
- **Validade:** reavaliar ao trocar Boot/Flyway/H2; não é regra universal do Flyway.

## DL-002 — Preservar os paths Tailwind reais nas próximas fases
- **Contexto:** o plano original usava `src/main/frontend/input.css`; a integração
  M1 mudou a fonte para `src/main/resources/static/css/input.css` e ajustou o script
  para Windows.
- **Aprendizado/ação:** não recriar o diretório previsto no plano ao implementar UI.
  Script Node direto, Docker COPY e exclusão Maven estão acoplados ao path real:
  `input.css` não entra no jar, `app.css` compilado entra. Se mover a fonte, atualizar
  esses três pontos e verificar jar/build; mover só a fonte deixa referências quebradas.
- **Evidência:** `package.json` script `build:css`, `Dockerfile` estágio CSS,
  `pom.xml` resources/excludes e `docs/handoff/01-setup.md` (arquivos/integração).
- **Validade:** enquanto esses paths permanecerem; substituir registro se reorganizados.

## DL-003 — Token CSRF lazy e commit antecipado de HTML
- **Contexto:** lista M2b com guia/cards/instâncias antes dos forms, Security CSRF lazy.
- **Aprendizado/ação:** teste HTTP real falhou ao criar sessão depois do response
  comprometido; MockMvc/checagem estrutural não reproduziram o problema. Materializar
  CsrfToken no controller antes da view em vez de esperar o primeiro formulário
  longo. Não resolver desativando CSRF ou reduzindo conteúdo arbitrariamente.
- **Evidência:** `ApplicationsController.initializeCsrf`, controller integrado e
  `StarterRealHttpTest`; após materialização GET real/lista com forms passou.
- **Validade:** Spring Security 6.5/Thymeleaf MVC com token lazy; reavaliar se mudar
  repositório de token ou estratégia de sessão/renderização.

## DL-004 — Referrer-Policy pode impedir mutações legítimas
- **Contexto:** MVC local com filtro estrito de Origin, Chromium/Playwright e HTTP loopback.
- **Aprendizado/ação:** sob `no-referrer`, POST real do formulário emitiu `Origin: null`
  e recebeu 403 apesar do CSRF presente. MockMvc com Origin explícita não reproduzia
  o bloqueio. `same-origin` fez o navegador enviar Origin correta e o cadastro/status
  passaram; não envia Referer para destinos externos. Não autorizar Origin nula nem
  remover CSRF para contornar o sintoma. Testar mutações em navegador real.
- **Evidência:** `MonitorSecurityConfiguration`, rejeição nula em
  `ModuleOneWebAndPersistenceTest` e smoke em `06-flow-refinement.md`.
- **Validade:** comportamento observado neste Chromium HTTP; reavaliar ao mudar
  política, navegador ou suporte HTTPS.
