# Handoff — Módulo 3: ingestão FILES e STARTER

## Resultado e escopo

M3 adiciona parser Java, leitura limitada por arquivos cadastrados e consumo dos eventos
estruturados do starter M2b. STARTER usa `BoundedStarterClient` e DTOs do protocolo; não
serializa snapshots em texto nem reparseia JSON. Dados livres do log não atravessam a
fronteira `conservative-v1`; não há regras detalhadas/Markdown (M4) nem dashboard (M5).

## Contratos efetivos

- `SourcePosition(sourceId,sourceRevision,fileIdentity,generation,startOffset,endOffset)`;
  `SourceCheckpoint(sourceId,sourceRevision,fileIdentity,generation,byteOffset)`.
- `StarterEventPosition(applicationId,instanceId,sequence)` e
  `StarterCheckpoint(applicationId,instanceId,sequence)` são separados dos bytes FILES.
- `LogEventParser.feed(LogLine,ParserContext)`, `flush(Instant,Duration,int)`,
  `hasPendingEvent()`, `idleFlushCount()`, `reset()`. Parser monta eventos; tailer só
  fornece bytes/linhas. `ParsedLogEvent`, `ExceptionCause`, `StackFrame`, `RawLogRecord`
  são transitórios.
- `FingerprintStrategy.version()/fingerprint(UUID,ParsedLogEvent)`,
  `SensitiveDataSanitizer.sanitize(ParsedLogEvent)`;
  `IngestionUnitOfWork.commit/commitStarter/advance/advanceStarter/checkpoint/
  latestCheckpoint/ensureGeneration/starterCheckpoint/available`;
  `IncidentRepository.findById/findRecent`; `IncidentRetention.prune`.
- `LogSourceReader` é porta sem NIO no core; `OpenFile` permite leitura bounded,
  seek/position para retomar, identidade opaca, tamanho e close.

## Pipeline e limites

- Poll de reconciliação 1s, scheduler serial, FILES só para alvos enabled/fontes
  configured, round-robin, máximo 100 arquivos ativos globais; diretório não recursivo
  limitado a 100 `.log` por fonte; leitor read-only, nofollow e revalida M2 em open.
- Bytes UTF-8 incremental com LF/CRLF, linha limitada 16KiB, chunk até 64KiB por
  arquivo/rodada; EOF parcial aguarda e END descarta continuação inicial sem LF.
- Parser Java/Spring: evento até 256KiB/1000 linhas, 32 causas/256 frames por causa;
  cabeçalho fecha evento anterior; causas principais e suppressed ficam distintas;
  `... N more`, Native/Unknown Source, prefixo de módulo, pacote alvo por limite de
  segmento, idle flush com flag. Fingerprint v1 SHA-256 estrutural length-prefixed.
- STARTER poll usa aplicações/instâncias presentes e conexão recente (`lastReceivedAt` dentro
  do lease M2b), confirma info/IDs e consome lote
  máximo configurado até o teto do protocolo (100); intervalo é precedido pelo cursor
  persistido. Gap que deixa um intervalo não contíguo é explicitamente retido/ignorado
  até haver cursor contíguo que permita avançar; não promete durabilidade/entrega do
  buffer volátil M2b. Bootstrap escolhido: iniciar no primeiro evento disponível da
  instância (ou sequência 1 se cursor vazio); buffer pode reportar gap.
- Fila local FILES fixa 100; DB indisponível pausa e retenta sem soltar evento pendente.
  M3 properties validam poll, lote, linha, evento, chunk, idle e retenção contra máximos.
- Retenção é porta `IncidentRetention.prune(now,days,max,batch)`, lote máximo 500,
  preservando checkpoints/cursor para não recontar depois da poda. A poda diária
  configurada usa 30 dias/10.000 como máximos absolutos.

## Sanitização e persistência

`ConservativeSanitizer` (`policyId=conservative`, `policyVersion=conservative-v1`)
remove mensagem, stack textual, logger/thread e nomes de arquivo/path; mantém IDs,
severidade, timestamps, classes/métodos estruturais validados e flags permitidas.
Persistência rejeita política diferente. STARTER preserva replay identity estruturada,
sem texto livre. M4 pode trocar a política para eventos novos mantendo a porta; histórico
conservador continua suprimido e não pode ser reconstruído.

`V4__incidents_and_checkpoints.sql` adiciona `incident`, `incident_occurrence`,
`source_checkpoint`, `starter_checkpoint`; unicidade de fingerprint por origem/app,
replay key e `(starter_application_id,instance_id,sequence)`, FKs para ambas as famílias,
checks de coordenadas e índices por aplicação/lastSeen/status/severidade e ocorrência.
Check constraints exigem coordenadas mutuamente exclusivas por origem e offsets/sequences
válidos.
V1/V2/V3 não foram editadas. JDBC adapter executa ocorrência/incidente/amostras/
checkpoint no mesmo método transacional; replay não incrementa contagem. A amostra é JSON
de `SanitizedLogEvent`, sem mensagem/log text/caminho. Ocorrências recentes limitadas a
100/incidente; primeira/última amostra mantidas; severidade máxima e reabertura de
RESOLVED, first/lastSeen monotônicos.

## Arquivos e ownership efetivo

- Orquestrador: novos modelos/portas em `core`, `ConservativeSanitizer`, `SourceLineDecoder`,
  `StarterEventMapper`, `IngestionCoordinator`, `LogIngestionScheduler`, properties,
  `IncidentIngestionPersistenceAdapter`, V4 e testes H2/decoder/sanitizer; guard de edição
  estrutural habilitada em serviços FILES/STARTER.
- Especialista parser: `JavaLogEventParser`, `StructuralFingerprintV1` e testes/fixture
  parser/fingerprint.
- Especialista filesystem: `FilesystemLogSourceReader`, testes filesystem. Identidade usa
  fileKey hashado sem stringify do provider; fallback root-relative/configurado, com
  limitação de substituição documentada quando provider não oferece key útil.
- Especialista geral: leu `docs/modules/02b-starter-integration.md` e atualizou somente
  prompts M3/M4/M5; trabalho conferido pelo orquestrador.
- Não houve mudanças em POM, security global, Docker ou rotas M2b.

## Testes e limites

`mvnw.cmd -B -ntp -pl monitor verify`: BUILD SUCCESS; **93 testes, 0 falhas, 0 erros,
6 skipped**. Inclui H2/Flyway V1–V4, parser/fingerprint, sanitizador, decoder, reader,
HTTP real starter, CSRF e integrações. Os 3 skips do reader e 3 skips do acesso permitido
de symlink são limitações Windows/permissão. Teste H2 cobre replay FILES, recorrência,
cursor STARTER, sanitização rejeitada e atomicidade de rejeição; não há smoke live scheduler
append->H2/restart, fila cheia, retenção após poda nem rollback forçado após inserções SQL
parciais com `@Transactional` integrado ao proxy. Esses cenários devem ser reforçados antes
de alegar aceite total de produção. `docker compose` não foi executado neste handoff.

Comandos adicionais finais após mudanças documentais não alteram código; execução Docker
segue pendente por daemon indisponível no ambiente anterior (handoffs M1/M2b).
Workspace não é repo Git; status/diff não disponível.

## Handoff M4/M5 e memória

M4 deve substituir a política para novos dados no protocolo compartilhado antes do
buffer/HTTP starter e manter defesa adicional no monitor. Nunca recuperar mensagens
conservative-v1. M5 pode usar `IncidentRepository`, origem do incidente e contratos de
presença integrada; não inferir ingestão a partir de conexão.

Revisão `domain-learning`: **nenhum aprendizado novo comprovado** que justifique registro;
`docs/domain-learnings.md` não foi alterado.
