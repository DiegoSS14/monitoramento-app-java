# Handoff M2b — integração starter local

## Estrutura e entrega
- Reactor `dev.logcontext:logcontext-parent:0.2.0-SNAPSHOT`, BOM Boot 3.5.16, Java21.
- `monitor`: app existente movida para monitor/src; único executável monitor/target/monitor.jar.
- `logcontext-protocol`: DTOs imutáveis/política conservadora Java pura. Evita copiar
  DTOs ou fazer starter depender de JPA/H2/executável. Sem dependências de produção.
- `logcontext-spring-boot-starter`: JAR comum, autoconfiguração via imports, opt-in;
  nunca servidor independente. Monitor depende dele somente em testes. Em M2b a captura
  era Logback-only; M2c adiciona adapter Log4j2 opcional sem o tornar dependência transitiva.
- CSS/package/lock/wrapper/docs/Docker na raiz; input/output em monitor/src/main/resources/static/css.
  Sources relativos templates/JS preservados; input excluído do JAR. H2 /data e
  V1/V2 preservados sem edição. Executar jar da raiz conserva ./data antigo.

## Contratos reais e identidade
- Protocolo package dev.logcontext.protocol: ProtocolV1, Severity, FrameSnapshot,
  CauseSnapshot (frames, truncated, suppressed separados), EventSnapshot,
  InfoResponse, EventBatchResponse, RegistrationRequest/Response, HeartbeatRequest,
  ConservativeEventSanitizer. schemaVersion=1, protocolVersion="1".
- ID externo `applicationKey` 1–80 ASCII letras/números/ponto/hífen/underscore.
  UUID aplicação derivado de UUID.nameUUIDFromBytes UTF8 de `logcontext:application:`
  + key, igual antes/depois de registrar. Instância UUID random por boot; porta nunca
  identidade. Snapshot ID é appUUID+instanceUUID+sequence.
- Registro idempotente; nome/pacote editados não são sobrescritos. Pacote divergente
  retorna conflito, sem revelar conteúdo da entrada. BootTime compara milissegundos
  porque H2 arredonda nanos; lease usa recebimento monitor, não relógio do alvo.
- Modelos IntegratedApplication/IntegrationInstance separados das fontes FILES.
  Sem encaixar URL em rootId/path. Arquivos avançados M2 continuam intactos.
- V3__starter_integrations.sql cria integrated_application (UUID/key único/name/
  basePackage/parser/enabled/version/timestamps) e integrated_instance (PK app+instance,
  bootTime/endpoint validado/protocolo/capabilities/lastReceivedAt, FK/índice lease).
  Nenhuma tabela/coluna de eventos, tokens, mensagem ou payload foi criada.

## Configuração e rotas
Instalação: `.\mvnw.cmd -pl logcontext-protocol,logcontext-spring-boot-starter -am install`.
Coordenadas consumidor: dev.logcontext:logcontext-spring-boot-starter:0.2.0-SNAPSHOT.
Publicação pública não existe. Consumidor independente em examples/target-fixture,
fora do reactor, compila resolvendo os JARs instalados no Maven local.

Alvo: logcontext.enabled=false default, monitor-url (base HTTP sem path), application-id,
base-package, integration-token, advertised-base-url (path /log-context/v1),
allowed-monitor-targets (lista host:porta), event-buffer-size <=1000,
event-buffer-bytes <=8MiB, minimum-level WARN default. Nome de spring.application.name
e ID fallback quando válido; pacote inferido somente se único pacote Boot inequívoco.
Config inválida deixa estado seguro; não deve impedir startup do alvo.

Monitor: MONITOR_INTEGRATION_TOKEN (mesmo token32–512 do alvo),
MONITOR_INTEGRATION_ALLOWED_TARGETS pares exatos host:porta para Docker.
GET /applications/connect guia de três passos, clipboard sucesso/negado fallback;
lista presença/instâncias, arquivo avançado e edição/habilitação integrada.
POST /integrations/v1/registrations e /heartbeats autenticados. Starter GET
/log-context/v1/info e /events?after=...&limit=... (instanceId opcional confirma boot).
No-store JSON; cursor último retornado, oldest/latestAvailable e gap explícitos.

## Fronteiras de segurança e limites
- Token Bearer não persistido nem inserido em snippets. Monitor autentica antes de
  ler body bounded256KiB. Exceção CSRF somente POSTs exatos de registro/heartbeat;
  forms preservam CSRF/Host/Origin. Sem autorização por sessão nesses endpoints.
- Starter filtro Servlet earliest-order só em info/events, auth também no controller;
  não substitui chain do consumidor. Chain host pode exigir exceção estrita dos GETs.
- URLs HTTP sem userinfo/query/fragment/redirect, path fixo. Loopback explícito aceito;
  host não loopback precisa allowlist exata de operador. Host/Origin humano do monitor
  continua loopback; `MONITOR_INTEGRATION_ALLOWED_INBOUND_HOSTS` permite pares exatos
  somente nos POSTs máquina sem Origin, ainda token-only. Teste nega o mesmo host
  nas páginas humanas e comprova 401 sem token no POST (não há bypass amplo).
- Cliente monitor BoundedStarterClient.info/events valida destino/body/MIME/timeouts
  e rejeita eventos sem conservative-v1/texto suprimido. Não existe worker M3 de leitura.
- Buffer limitado1000 eventos E8MiB, evento32KiB, mensagem8KiB (suprimida),32causas/
  256frames; lote default25/max100 e resposta256KiB real. FIFO overwrite gap, sem
  durabilidade, boot novo descarta buffer, história antes do ready não capturada.
- Appender preserva níveis/appenders, WARN/ERROR default, não faz HTTP/DB em append;
  snapshot não guarda Throwable/ILoggingEvent/MDC/argumentArray. Logger/mensagem/thread/
  caminhos são suprimidos; classes/métodos validados. Suppressed separados, cause
  interna de suppressed omitida com flag nesta versão. Não promete custo zero.
- Heartbeat10s/retry exponential+jitter até60s; offline após30s. Restart monitor só
  conecta ao receber presença nova. Enabled monitor não para/altera processo alvo.
- Limites aplicações20/habilitadas10 verificados em registro com soma FILES+STARTER;
  instâncias até200. Rate limit50 requests/s no serviço. Cadastro/enable de ambas
  origens usam `lockCapacity()` sobre baseline com SELECT FOR UPDATE na transação;
  contadores do repository M2 agora incluem ambas origens. Sem migration aplicada alterada.

## Ownership e comandos observados
Orquestrador: move/poms/build/protocolo, schemaV3, receptor/HTTP/client/security,
models/controllers monitor, testes reais/fronteira e docs. Spring specialist:
starter/src e testes; rodada adicional teste lease/migration exclusivo monitor.
Thymeleaf specialist: templates/js/testes UI. UX somente leitura inicial/final.

- Reactor verify inicial: sucesso protocolo1/starter32/monitor36 (3 skips symlink).
- `npm.cmd run build:css; .\mvnw.cmd -B -ntp install`: BUILD SUCCESS,
  protocolo1/starter32/monitor44; 0falhas/erros,3skips symlink plataforma/conta Windows.
  Install comprovou artifacts no Maven local. Não equivale a publicação pública.
- `.\mvnw.cmd -B -ntp -f examples/target-fixture/pom.xml verify`: sucesso consumidor
  independente; compilação/repackage, sem testes próprios (teste HTTP está no monitor).
- StarterRealHttpTest: monitor +2 servidores MVC em portas reais aleatórias,
  registro->info->eventos suprimidos/401/UI conectada; mesmo applicationKey2instâncias.
- IntegrationBoundaryTest: token/CSRF/PRG/escaping, SSRF inválido, oversized413,
  Origin negado, prefixo não recebe bypass, heartbeat não reabilita, registro idempotente.
- IntegrationLeaseMigrationTest: H2 arquivoV1/V2->V3 conserva UUID/revisão/fonte
  arquivada; clock controlado expiração30s/restart/heartbeat sem sleeps.
- Browser Playwright: guia renderizado, dependency XML correta, clipboard negado
  revelou1textarea visível; mobile390x844 inicialmente apontou overflow passo3,
  corrigido e reverificado sem overflow de página no jar final. Clipboard simulado
  com Promise resolvida exibiu sucesso; denied exibiu seleção manual. Não é auditoria acessibilidade.
- docker compose --env-file .env.example config: sucesso configuração loopback/
  volumes/read-only/token vazio safe. docker info: daemon Linux indisponível;
  build/up/container smoke não executados.

## Lacunas e próximo módulo
Não implementa ingestão/incident/fingerprint/Markdown/dashboard final. M3 deve consumir
FILES por parser e STARTER estruturado sem JSON->texto, replay app+instance+sequence,
cursor atomicamente com ocorrência/incidente. Lacunas explícitas e bootstrap END ou
histórico bounded; fingerprint comum. V4 próxima migration, não editar V1/V2/V3.
M4 política detalhada compartilhável antes de buffer/HTTP e defesa adicional monitor;
M5 origem/presença/instâncias separadas do status incidentes. Prompts03/04/05 revisados.

Rodada final: controllers humanos extraídos para
`IntegratedApplicationManagementService` e porta repository sem JPA; findById/edit/
setEnabled com versão/flush seguro. `verify` final passou protocolo1/starter32/
monitor48 (81 testes totais;3skips),0falhas/erros. Install final também passou após
validação estrita de capabilities/protocolo/token. Um repackage falhou por jar em uso
pelo smoke Windows; processo smoke encerrado e build completo repetido com sucesso.

Lacunas a revisar antes de ampliar suporte: modelo core unificado das duas origens;
teste de estresse concorrente específico para limite entre FILES/STARTER ainda não
executado (lock compartilhado implementado, regressão verify passou); presença atual mede recebimento
heartbeat, não prova probe de alcance de todo endpoint; BoundedStarterClient validado
mas não executa polling automático; não há verificação Docker runtime. Token errado
não cria cadastro público/persistente (UI apresenta instrução genérica, não atribui
estado de autorização a identidade não autenticada). Não afirmar suporte universal,
sanitização absoluta ou impacto zero.

Memória: revisão curta identificou armadilha comprovada CSRF lazy em HTML longo
(DL-003), registrada pelo orquestrador; decisões restantes ficam nos contratos.
