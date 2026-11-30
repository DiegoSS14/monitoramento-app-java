# Handoff Módulo 4 — Sanitização e contexto

## Resultado

M4 trocou a supressão para novas entradas por `detailed-v1`, compartilhada no JAR puro
`logcontext-protocol`, conectada no starter antes do buffer/HTTP e repetida pelo monitor
antes de gravar e antes de gerar contexto. Implementou formatter Markdown bounded e
`GET /incidents/{id}/context`. Não implementa dashboard, clipboard ou integração IA.

## Divisão efetiva

- Orquestrador: integrou wiring starter/monitor, validação de persistência, modelo
  sanitizado M3 com campos livres limpos, contexto/service/controller/testes e docs.
- `spring-boot-specialist` sanitização: `SensitiveTextSanitizer`, overload detalhado e
  testes em protocol; não alterou DTO wire/schema.
- `spring-boot-specialist` formatter: `ContextSnapshot`, `ContextFormatter` e testes
  core puro. Sem build delegado para serializar o reactor e target compartilhado.
- Nenhuma migration; nada em V1–V4 foi editado.
- Não houve delegação Thymeleaf/UX; dashboard pertence a M5.

## Contratos e classes

- `ProtocolV1.DETAILED_POLICY = "detailed-v1"`; `CONSERVATIVE_POLICY` continua
  `"conservative-v1"`; schema/protocolo v1, limites de eventos, mensagem e HTTP não mudaram.
- `SensitiveTextSanitizer.sanitizeLogger(String)`, `.sanitizeMessage(String)` e
  `.sanitizeBoundedText(String,int)` é implementação Java pura única, reutilizada pelo
  protocolo, monitor e formatter-context service. Entrada maior que limite falha fechada.
- `ConservativeEventSanitizer.sanitize(..., Severity, String logger, String message,
  List<CauseSnapshot>, Set<String>, boolean)` retorna `EventSnapshot detailed-v1`;
  assinatura antiga segue emitindo `conservative-v1` suprimido para compatibilidade.
- Starter `LogContextAppender` obtém formatted message/logger transitoriamente, sanitiza
  via protocolo antes de `EventBuffer.add`; Throwable continua só estrutural.
  `EventBuffer` aceita snapshots históricos `conservative-v1` suprimidos ou `detailed-v1`
  com texto sanitizado presente e limitado.
- Monitor `ConservativeSanitizer implements SensitiveDataSanitizer` preserva a porta;
  nova política `rule-based/detailed-v1`. Campos M3 `SanitizedLogEvent` agora incluem
  `message/logger/thread/stackTraceText`, nullable e já sanitizados, mas grava JSON
  serializado em CLOB; sem mudança de columns/migration. Fingerprint é
  calculado da estrutura original antes da sanitização. Replay/checkpoints ficam intactos.
- `ContextSnapshot` em `core.context`; `ContextFormatter.format(ContextSnapshot)` puro
  Java, evidência delimitada e limite 32KiB UTF-8, fence dinâmico, valores de nome e
  instruções tipo heading escapados/retirados para que texto hostil não injete seção.
- `ContextGenerationService.generate(UUID incidentId, UUID selectedApplicationId)` usa
  `IncidentRepository.findById`, seleção da aplicação FILES/STARTER, valida/re-sanitiza
  dados livres existentes e classe/método/causas. Nome local da aplicação também cruza
  as mesmas regras. Conservative histórico mantém texto null sem tentativa de reconstrução.
- Endpoint `GET /incidents/{id}/context[?applicationId=<uuid>]`: MIME
  `text/plain;charset=UTF-8`, `Cache-Control: no-store`; sem payload em query. UUID ruim
  400, incidente ausente/mismatch 404, erro interno corpo genérico.

## Regras/cobertura e limitações

Ordem em protocol: bounded prefix -> ANSI/controles -> PEM e credenciais multiline ->
JDBC/URIs de conexão suportadas/strings `server|host|datasource|uid|password` -> source
location/path -> Authorization Bearer/Basic -> Bearer/Basic -> JWT -> chaves token/password/
senha/secret/api-key/access/refresh/client-secret -> URL userinfo/query secret -> email ->
CPF com/sem pontuação. Marcadores incluem `[REDACTED:TOKEN]`, `[REDACTED:EMAIL]`,
`[REDACTED:CPF]`, `[REDACTED:CONNECTION]`, `[REDACTED:CREDENTIAL]` e `[REDACTED:PATH]`.
Matching heurístico, sem promessa de detectar todo segredo; URL userinfo e conexões
não-Web podem variar. Teste de regex é por entrada adversarial limitada, sem benchmark.
Regra estrutural de classe/método segue gramática Java, max de causas/frames protocol.

O `SanitizedLogEvent` do M3 não continha payload textual; dados dessa história ficam
indisponíveis para sempre. O appender M4 lê formatted message e logger transitoriamente,
sanitiza-os antes do buffer/HTTP; a stack Throwable STARTER permanece estrutural e não
há stack textual nesse caminho. FILES novas incluem message/logger/thread e stack limitada
já sanitizadas. Sanitização é heurística e não neutraliza universalmente prompt injection.

Exemplo sintético: `password=synthetic-secret user@example.test` exporta com valor removido
por `[REDACTED:TOKEN]` e `[REDACTED:EMAIL]`; strings de conexão inteiras viram
`[REDACTED:CONNECTION]`. Nenhum texto alvo é enviado a serviço remoto.

## Persistência e compatibilidade

Sem migration. `first_sample`, `last_sample`, `sanitized_sample` já são CLOB JSON; campos
opcionais do DTO foram acrescentados nesse JSON existente. Schema relacional V4 e replay
keys intactos. Linhas históricas V1–V4 sem os novos campos leem como null; `conservative-v1`
continua aceito em mapper/client/persistência para consumo histórico, nunca reprocessado.
Novos eventos FILES/STARTER persistem policy `rule-based/detailed-v1`.

## M5 handoff

M5 usa `IncidentRepository.findById/findRecent` para projeções sanitizadas, e o endpoint
contexto para exportação/cópia manual. Não lê JPA/entities/arquivo bruto nem reconstrói
conservative-v1. Seleção mismatch continua 404. UI/clipboard/atualização são M5.

## Verificações

Delegados reportaram `mvn -B -ntp -pl logcontext-protocol clean test` com sucesso,
6 testes (relato deles, separado da verificação integrada). Comando integrado do orquestrador
`mvnw.cmd -B -ntp -pl logcontext-protocol,logcontext-spring-boot-starter,monitor -am verify`
concluiu BUILD SUCCESS (protocolo 6, starter 33, monitor 102; 0 falhas/erros; 6 skipped
por symlink/permissões Windows), e empacotou `monitor/target/monitor.jar`. Execução posterior
`npm.cmd run build:css; if ($?) { .\mvnw.cmd -B -ntp verify }` também concluiu BUILD SUCCESS:
CSS Tailwind 4.3.5, os mesmos totais de testes e jar executável. Saída integral preservada
na sessão anterior em `tool_21e614216001sWz1E43ZLI0Ba6`. `docker info` falhou por daemon
`dockerDesktopLinuxEngine` ausente, então smoke/build container não rodou.

Após corrigir a documentação e o JavaDoc do snapshot, executei novamente
`.\mvnw.cmd -B -ntp verify`: BUILD SUCCESS, protocolo 6, starter 33, monitor 102, 0
falhas/erros e 6 skipped; o jar foi reempacotado. Saída integral preservada em
`tool_21e636408001OYfdVuzbvFUZLN`.

Revisão final confirma em `LogContextAppenderTest` que formatted message é lida e que o
payload serializado no buffer não contém credenciais sintéticas; `ContextGenerationService`
seleciona lastSample quando existe e usa firstSample somente como fallback. `ContextFormatterTest`
cobre saída bounded UTF-8, fences equilibrados, dados faltantes, locale e texto hostil.

Aprendizado: nenhum novo aprendizado comprovado relevante; `docs/domain-learnings.md`
inalterado (DL-001–003 seguem pertinentes aos assuntos respectivos).
