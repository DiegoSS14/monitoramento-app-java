# Módulo 3 — Leitura, parser Java e deduplicação

Copie todo o bloco abaixo para um novo chat neste workspace.

```text
Atue como engenheiro sênior Java 21 especializado em processamento de logs e
persistência transacional. Implemente SOMENTE o Módulo 3 do Monitor de Logs &
Contexto para IA. Responda em português e atue como monitor-orchestrator.
Autorizo explicitamente os subagentes e as duas instâncias especializadas abaixo.

OBJETIVO
Adaptação obrigatória pós-M2b: ler também `docs/handoff/02b-starter-integration.md`.
O reactor real contém `monitor` executável, `logcontext-protocol` Java puro e
`logcontext-spring-boot-starter` JAR comum; starter depende do protocolo, nunca do
monitor/JPA/H2. M3 consome origem FILES ou STARTER. FILES segue parser Java; STARTER
é consumido como DTOs de eventos estruturados do protocolo via `BoundedStarterClient`
e nunca é convertido em texto/JSON para reparsing. Não presumir que M2b já possui
polling automático: implementar a coordenação de ingestão deste módulo usando o
cliente existente, sem duplicar nem redefinir o contrato HTTP.
Checkpoint e replay STARTER identificam cada evento por `applicationId` (UUID estável
do monitor), `instanceId` e `sequence`; `applicationKey` externo não substitui essa
identidade e porta não é identidade. Replay dessa chave não é nova ocorrência; a mesma
fingerprint em outro evento/sequence pode ser recorrência. Escolher bootstrap no fim
(`latestAvailable`) ou histórico bounded disponível. Cursor é o último evento
processado/retornado, não o maior existente; tratar `gap` e reinício/instância
explicitamente. Buffer do starter é volátil e bounded: gap indica perda possível,
nunca entrega durável ou exactly-once. Persistir ocorrência/incidente e checkpoint
STARTER atomicamente. Aplicar a mesma distinção atômica entre ocorrência e fingerprint
para FILES. Políticas, limites e autenticação M2b continuam vigentes. V3 já existe
para integrações; migration de ingestão é V4, após V3, sem editar V1/V2/V3 aplicadas.
Inspecione os números reais antes de criar migration.
Preservar também os limites/auth de M2b no consumo: token Bearer nunca vai a DB/UI/logs,
autenticar info/eventos e não afrouxar CSRF/Host/Origin humanos; só as rotas máquina
exatas mantêm exceção token-only. Usar o cliente bounded existente: evento até 32KiB,
mensagem até 8KiB já suprimida, 32 causas/256 frames por causa, lote default 25/máximo
100 e teto de resposta 256KiB (body de entrada máximo 256KiB); buffer remoto máximo
1000 eventos E 8MiB, volátil. Estes limites de wire STARTER não substituem os bounds
independentes do parser FILES (evento até 256KiB/1000 linhas, linha 16KiB).
Respeitar timeouts, MIME, redirects negados e destino HTTP validado/allowlist do
`BoundedStarterClient`; não criar cliente/endpoint alternativo, polling sem limites ou
aceitar URL anunciada arbitrária. Manter também ingestão local bounded/backpressure.
Preservar limites compartilhados do monitor: 20 aplicações, 10 habilitadas, até 200
instâncias integradas, 50 requests/s no serviço e reserva concorrente de capacidade
somada entre FILES+STARTER. O limite de fontes FILES M2 continua próprio; não contá-las
como instâncias nem duplicar aplicações em heartbeats.
Ler/acompanhar fontes cadastradas, agrupar eventos Java multilinha, extrair causa
raiz/frame alvo, gerar fingerprint, distinguir replay de recorrência e persistir
incidentes sanitizados. Sanitizador conservador é obrigatório já neste módulo.
Não implementar regras completas de sanitização/Markdown ou dashboard final.

CONTEXTO E DEPENDÊNCIAS
Stack fixa: Java 21/Maven/Boot 3.5.16 no monitor e suporte declarado Boot 3.5.x no
starter, MVC/Thymeleaf/Tailwind 4, H2/JPA/Flyway, Security com CSRF, Docker não-root,
DB /data e raízes de logs read-only. Pacote do monitor `dev.logcontext.monitor`;
`logcontext-protocol` não depende de Spring/JPA/HTTP e o starter não depende do
monitor/JPA/H2. Core do monitor sem Spring/JPA/HTTP/NIO; application coordena,
adaptadores parser/java, out/filesystem, cliente STARTER e out/persistence integram
infraestrutura. Use o `BoundedStarterClient` real do monitor para info/eventos; M2b
validou o cliente e os endpoints, mas não implementou worker de polling. Modelos reais
M2b incluem `IntegratedApplication` e `IntegrationInstance` separados de
`MonitoredApplication`/`LogSource`; V3 cria `integrated_application` e
`integrated_instance`, sem tabelas de eventos. Protocolo real inclui `ProtocolV1`,
`EventSnapshot`, `EventBatchResponse`, `InfoResponse` e
`ConservativeEventSanitizer`; reutilize-os e não copie DTOs nem presuma assinaturas.
Leia AGENTS.md, docs/architecture.md, handoff/01-setup.md e handoff/02-applications.md
sob docs, e arquivos reais. M2 deve possuir MonitoredApplication, LogSource,
AllowedLogRoot, LogSourceAccess, MonitoredApplicationRepository, cadastro web e V2.
Use os contratos reais; documente adaptações justificadas. Preserve configurações,
rotas e migrações. Falta material de M1/M2 é bloqueio, não autorização para reescrever.
O produto não envia dados à IA nem lê código-fonte.

CONTRATOS DO MÓDULO
- Para FILES, checkpoint por fonte/revisão, identidade opaca de arquivo, geração e
  intervalo de bytes; avançar somente após evento completo consumido. Para STARTER,
  checkpoint por `applicationId+instanceId+sequence`, separado do cursor de arquivo.
  Integrar aos contratos reais existentes; não impor ao protocolo HTTP novos campos,
  interfaces ou assinaturas.
- LogEventParser: estado por arquivo, feed de linhas, flush limitado e reset;
  ParsedLogEvent com severidade/timestamp/mensagem/cadeia/frames/flags/origem.
- ExceptionCause/StackFrame e RawLogRecord são transitórios, nunca entidades.
- FingerprintStrategy pura e versionada, SensitiveDataSanitizer,
  SanitizedLogEvent, Incident/Occurrence, IncidentRepository e IngestionUnitOfWork.
- `ConservativeEventSanitizer` do `logcontext-protocol` usa `conservative-v1` e suprime
  texto livre antes do buffer e HTTP no starter. No monitor, validar/defender a mesma
  fronteira antes de persistência, apresentação e logging interno; nenhuma falha pode
  fazer fallback para texto bruto. M4 introduzirá regras detalhadas compartilháveis
  antes do buffer/HTTP no starter e defesa adicional no monitor.
- Criar V4 após V3 para ingestão; unicidade de replay e checkpoints FILES/STARTER,
  FKs e índices conforme modelos reais, preservando as migrations aplicadas.

EXECUÇÃO MULTIAGENTE — RESPONSABILIDADES E ORDEM
1. monitor-orchestrator verifica M2 e define/cria contratos compartilhados do core:
    eventos/causas/frames, linha com offsets, parser feed/flush/reset, checkpoint/replay
    de FILES e STARTER, SanitizedLogEvent/sanitizer, fingerprint e unidade transacional.
   Fixar quem monta eventos (parser) e quem entrega linhas (tailer); estabelecer
   bounds, EOF/idle, troca de geração e confirmação de commit antes de delegar.
2. Rodada paralela: invocar duas instâncias de spring-boot-specialist com escopos
   distintos, até 2 especialistas implementando simultaneamente:
   - Instância parser: adapter.parser.java, implementação pura de fingerprint em
     core.incident e testes/fixtures de parser/fingerprint atribuídos. Recebe linhas
     completas e origem; não abre arquivos nem grava DB. Não altera tipos/portas core.
   - Instância filesystem: tail/poll/watch/descoberta em adapter.out.filesystem e
     testes de leitura/rotação atribuídos. Usa a interface do parser definida, sem
     reimplementar parsing ou commit DB; respeita acesso seguro existente do M2.
    - monitor-orchestrator: adaptação conservadora do evento estruturado STARTER sem
      reparsing, coordenação em application.ingestion, adapter persistence de
      incidentes/checkpoints, V4, escritor transacional, retenção, lifecycle/config e
      testes H2 de replay/rollback.
     Possui contratos core, wiring e esses arquivos; não duplica parser/tailer.
 3. Integração em etapas: validar parser/fingerprint e leitura isoladamente; conectar
    FILES leitura->parser->fingerprint->sanitização->commit e STARTER
    fetch bounded->evento estruturado->fingerprint->defesa/sanitização->commit.
    Não habilitar ingestão em runtime antes de testar supressão `conservative-v1`,
    rollback e confirmação segura dos dois checkpoints. Executar integração de append,
    replay, restart, rotação, gap e poda; revisar DB/logs sem expor payload bruto.
4. Delegações contêm contratos reais, invariantes, arquivos exatos permitidos, testes
   e retorno com símbolos/decisões/comandos/resultados/bloqueios. Fixtures de parser
   e filesystem usam caminhos distintos; um dono por arquivo. Mudanças de contrato,
   migrations, pom, configuração global, Docker e docs são coordenadas pelo orquestrador.
   Especialistas solicitam ajuste de interface, nunca criam versões incompatíveis.
   Não usar agentes UI neste módulo nem paralelizar M4. Builds e testes com target,
   DB/porta compartilhados são serializados; paralelo apenas com recursos isolados.
5. Se uma instância estiver indisponível, documentar e assumir o pacote explicitamente.
   Orquestrador verifica integração e critérios; handoff identifica cada pacote real,
   assinaturas finais, testes de fronteira e limitações, sem afirmar delegação fictícia.

REQUISITOS DE LEITURA
1. Apenas aplicações habilitadas. Isolar offset/buffer/assembler por arquivo; raiz
   segura revalidada em cada abertura/reabertura via contrato do M2. Nunca escrever
   nos logs alvo. Alterações estruturais requerem desativar; retomada usa nova revisão.
2. Diretório não recursivo *.log, até 100 arquivos/fonte e 100 ativos globalmente.
   Descobrir arquivo novo, permissões/ausência e estados seguros WAITING_FILE,
   WATCHING, UNREADABLE, PAUSED, BACKPRESSURE, LIMIT_REACHED.
3. Polling 1s como garantia de reconciliação; WatchService opcional como aceleração.
   Não confiar só em eventos de filesystem em volumes Docker Desktop.
4. Leitura bytes UTF-8 incremental, LF/CRLF, preservando unicode/newline partidos.
   Decoder inválido vira marcador/flag sem copiar entrada no erro.
5. Posição inicial END por padrão ou BEGINNING explícito. Checkpoint persistido
   prevalece após restart; arquivos surgidos após monitor iniciar começam em zero.
   END com linha parcial descarta sua continuação até newline.
6. Identidade opaca de arquivo + geração; não usar só path/mtime. Rename/recreate:
   drenar descritor velho bounded e ler novo em zero. Copytruncate (tamanho<offset):
   geração nova em zero. Documentar limite de truncar/crescer acima do offset entre
   polls; não prometer exactly-once universal em filesystem.
7. Linha incompleta em EOF aguarda; stack trace idle 2s fecha evento com flag,
   continuação tardia vira órfão marcado. Shutdown drena queue limitada, fecha recursos
   e não avança checkpoint sobre linha sem newline/evento pendente.
8. Limites configuráveis com máximos absolutos: linha 16KiB, evento 256KiB/1000 linhas,
   32 causas/256 frames por causa, fila 100 eventos, chunk 64KiB/arquivo/rodada.
   Ao exceder evento, manter marcador e drenar até próxima fronteira sem criar milhares
   de eventos fictícios. Scheduler justo; sem executor/fila/buffer ilimitado.
9. DB indisponível pausa intake/backpressure; não descartar silenciosamente.
   Erros internos usam IDs/códigos, jamais payload ou caminhos host.

PARSER E FINGERPRINT
10. Formato texto Spring Boot padrão com timestamp ISO/local e nível; logger/thread
    opcionais. Novo cabeçalho fecha evento; at/Caused by/Suppressed/... N more e
    continuação compõem mesmo stack trace. Formatos não suportados têm flag UNKNOWN.
11. Causa raiz é última causa da cadeia principal; Suppressed não substitui a raiz.
    Expandir ... N more com bounds. Suportar Native Method, Unknown Source,
    inner classes e prefixo de módulo sem inventar frames/linhas ausentes.
12. Primeiro frame alvo: primeiro frame da raiz sob basePackage + '.'; fallback
    cadeia principal profunda->wrapper; ausente explicitamente se não encontrado.
    Pacote parecido não é match. Preservar classe/método; linha não entra na chave.
13. Incidentes para WARN/ERROR/FATAL e UNKNOWN com exceção reconhecida. INFO/DEBUG/TRACE
    sem exceção e UNKNOWN sem estrutura só avançam posição em fronteira segura.
14. Fingerprint v1 SHA-256 de campos com serialização inequívoca: applicationId,
    rootExceptionClass, applicationFrame class/method. Fallback sem frame alvo:
    primeiro frame estrutural da raiz; sem frames: logger validado e severity.
    Sem exceção usar logger validado + severity + frame disponível, LOW_CONFIDENCE.
    Gramática Java/limites valida identificadores; inválidos são sentinelas constantes.
    Mensagem, timestamp, linha, thread, caminho e dados pessoais nunca entram na chave,
    nem por hash. Campos estruturais são calculados antes do mascaramento textual.

FRONTEIRA SANITIZADA E PERSISTÊNCIA
15. `conservative-v1` é a política real do M2b no protocolo: no starter suprime
    mensagem, logger/thread livres, stack textual/paths antes do buffer e HTTP, e
    preserva apenas IDs, severidade, instantes, classes/métodos estruturalmente
    validados e flags. No monitor, validar/reaplicar defesa conservadora antes de
    persistir; evento de outra policy ou com texto livre não é aceito como sanitizado.
    `SanitizedLogEvent` registra policy/version e motivos sem valor original. Falha
    fecha a fronteira: conteúdo suprimido + `SANITIZATION_FAILED`, sem fallback para
    bruto. Nenhuma coluna bruta, logger de objeto de evento ou endpoint de debug bruto.
    Não implementar as regras detalhadas M4 neste módulo.
16. Replay FILES usa identidade da fonte/revisão/arquivo/geração/intervalo completo de
    bytes; replay STARTER usa `applicationId+instanceId+sequence`. Mesma chave não
    aumenta contagem; outra chave com a mesma fingerprint pode aumentar. Cursor remoto,
    checkpoint durável e ocorrência são confirmados atomicamente no monitor; não
    afirmar durabilidade do buffer starter. Ao receber `gap`, registrar estado/lacuna
    de forma explícita e retomar conforme política de bootstrap acordada, sem inventar
    eventos nem ocultar perda.
17. Escritor serial com transações curtas: occurrence única, incidente, count,
    firstSeen/lastSeen, amostra sanitizada e checkpoint no mesmo commit. Retry após
    crash não duplica. Linha ignorada também só avança posição completa com segurança.
18. Status OPEN/IN_PROGRESS/RESOLVED. Nova ocorrência reabre RESOLVED; severidade do
    incidente é maior observada. lastSeen não retrocede com log histórico; timestamp
    inválido/ausente usa ingestionTime com flag. Relógio injetável para testes.
19. Retenção: primeira/última amostra e 100 ocorrências recentes/incident;
    30 dias ou 10000 incidentes globais, poda em lotes pelo mais antigo. Contagem não
    é tamanho das amostras. Checkpoint/watermark por geração sobrevive à poda para
    não recontar replay cujo registro de ocorrência já foi removido.
20. Consulta interna mínima sanitizada para validar integração; não criar dashboard.
    Permitir histórico via IncidentRepository para próximo módulo, com DTOs sem JPA.

CRITÉRIOS DE ACEITE/TESTES MÍNIMOS
- Fixtures sintéticas: nested causes, suppressed, ... N more, pacote semelhante,
  sem frame alvo, Native/Unknown, multiline, cabeçalhos válidos e inválidos.
- Fingerprint: muda com causa/frame/app; permanece igual com linha/timestamp/mensagem;
  fallback marcado e delimitadores de campos sem colisão estrutural trivial.
- Filesystem temporário: append, unicode partido, CRLF, EOF parcial, arquivos novos,
  rename/recreate/copytruncate, isolamento de duas fontes, reabertura com symlink,
  shutdown/restart com checkpoints. Testes sem sleeps longos, relógio/scheduler controlável.
- Limites: linha/evento gigante, queue cheia, DB falhando, chain/frame excessivo e
  fonte inacessível não esgotam memória nem vazam entrada nos erros.
- H2/Flyway reais: replay idempotente, recorrência aumenta, aplicação separa chave,
  reopen de resolvido, rollback atômico e recuperação simulada entre parse e commit.
- Integração STARTER com servidor/cliente HTTP reais: consumir DTO estruturado sem
  reparsing, checkpoint por applicationId+instanceId+sequence, paginação sem salto,
  reinício de instância, cursor/gap e rollback sem avançar cursor indevidamente.
- Retenção: count histórico e replay protegido após poda de occurrences/incident.
- Fixture contendo token/e-mail/CPF sintéticos: nenhum valor original no banco,
  logs internos capturados ou projeções. Valide via adapters reais, não só mocks.
- Rodar verify e smoke Compose append->DB->restart quando disponível; relatar
  precisamente comandos/resultados, testes skipped e limitações de plataforma.

ENTREGA/HANDOFF
Antes da entrega, aplique a skill domain-learning para uma revisão curta de
aprendizados comprovados, sem subagente adicional. O orquestrador é o único editor
de docs/domain-learnings.md: registre só conhecimento novo importante que evite
erro/decisão futura; não copie requisitos ou handoff. Concluir que não houve
aprendizado novo é um resultado válido e não exige editar a memória.
Durante o trabalho, consulte registros apenas em regra complexa ou erro recorrente.
No handoff, indique IDs adicionados/atualizados ou ausência de aprendizado novo.
Atualize docs/architecture.md e crie docs/handoff/03-ingestion.md com interfaces
reais, pipeline FILES/STARTER, schema V4/índices, limites, checkpoint/replay/retention,
parser suportado, política conservative-v1 e testes. Explique troca do sanitizador no M4, sem recuperar
texto histórico suprimido. Pare após M3; não implementar sanitização detalhada/Markdown/UI final.
```
