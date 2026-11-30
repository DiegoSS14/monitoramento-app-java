# Handoff Módulo 5 — dashboard de inspeção

## Resultado e limites

M5 integra seleção por aplicação, consulta paginada, inspeção de amostras já sanitizadas,
status otimista, presença STARTER e cópia manual do Markdown M4. Não altera migrations,
replay/checkpoints, pipeline de ingestão, protocolo ou integração IA. O guia
`/applications/connect`, snippets e CSRF foram preservados. Presença indica heartbeat
observado, não evento analisado; status de incidente permanece separado.

## Contratos e rotas reais

- `IncidentQuery(applicationId,severity,status,fromInclusive,toExclusive,page,size)`;
  app é obrigatória para resultados, range UTC é `[fromInclusive,toExclusive)`, UI padrão
  25 e máximo 100. `IncidentPage(incidents,filteredTotal,applicationTotal,page,size)`.
- `IncidentQueryRepository.search(query)`; adapter JDBC filtra no banco, faz count total
  e filtrado, seleciona colunas/amostras somente da página e ordena `last_seen DESC,id ASC`.
  Sem N+1 de incidente. Application choices une tabelas FILES/STARTER; selects só contam
  identidade de aplicação, não de instância.
- `IncidentDashboardRepository` expõe `ApplicationChoice`, `FileSource`, `SourceSummary`,
  `StarterInstanceSummary`, `IncidentDetailData`; service cria projeções seguras. Amostras
  de CLOB são limitadas a 1 MiB, JSON inválido/ausente suprimido, policy/version aceita e
  texto livre revalidado com `SensitiveTextSanitizer`. Histórico conservative-v1 permanece
  sem reconstrução de texto. `th:text`, nenhum `th:utext`.
- FILES mostra fontes `configured=true` e seus estados existentes (`READY`, `WAITING_FILE`,
  `UNREADABLE`), sem afirmar que READY prova leitura. STARTER usa `IntegrationUseCases`
  para presença conectada/offline sob lease 30s e monitor-start, lista instâncias por
  applicationId+instanceId e porta somente validada. Sem instância: aguardando conexão.
  `SOURCE_GAP` é buscado nas ocorrências STARTER retidas e explica possível perda de buffer
  volátil/cursor; não promete entrega.
- `Fingerprint.lowConfidence` não é persistido por M3. Dashboard usa projeção conservadora
  se classe da causa raiz ou frame alvo persistido está ausente; não recupera flag histórica.
- Rotas: GET `/` -> redirect `/incidents`; GET `/incidents`; GET `/incidents/fragment`;
  GET `/incidents/{id}`; POST `/incidents/{id}/status`; GET M4
  `/incidents/{id}/context?applicationId=...`. UUID/enums/datas inválidos 400; app ou
  incidente ausente/mismatch 404. Datas HTML são dias UTC estritos; `to` inclusivo na UI
  vira limite exclusivo no dia seguinte.
- Mutação CSRF, WebDataBinder allowlist. Status exige `expectedStatus`, `expectedOccurrenceCount`,
  `expectedLastSeen`; SQL compare-and-set verifica id+status+count+lastSeen e atualiza
  somente status. Nova ocorrência enquanto detalhe aberto produz conflito seguro via PRG.
- View names `incidents/list`, `incidents/fragment`, `incidents/detail`. Fragment root
  `#incident-results`, `data-incident-results`; somente lista/contadores são atualizados.
  Fonte/resumo não está no fragmento.

## Apresentação e comportamento JS

`incidents/list.html` tem seleção da aplicação, filtros severidade/status/período, ações
FILES/STARTER quando vazio, resumo saúde/presença, estados vazios separados e links
compartilháveis. Lista usa cards mobile, badges textuais, causa/frame, LOW_CONFIDENCE,
first/lastSeen, contagem e flags/policy da amostra selecionada. Detalhe distingue evidência
estrutural de diagnóstico, mostra primeira/última amostra sanitizada selecionável, origem,
política/flags e formulário CSRF.

`incidents.js`: poll a cada 3s (uma requisição por vez), query string preservada; pausa
em aba oculta, foco/seleção nos resultados, controle Pausar/Retomar, retry com backoff
limitado. Substitui somente `#incident-results`, sem detail/filtro/foco/scroll. Clipboard
somente após clique: busca Markdown do endpoint, verifica HTTP, tenta `writeText`; sucesso
só depois da Promise. Negado/indisponível mostra textarea readonly + seleção/cópia manual;
falha HTTP não vira texto a copiar. Sem localStorage, origem externa ou geração de prompt
no browser. Sem JS, refresh e formulário status seguem funcionais.

CSS: classes estáticas compiladas pelo build Tailwind existente. Nenhuma dependência,
migration ou índice novo; V4 existente serve às consultas.

## Arquivos principais / ownership

- Orquestrador: contratos `IncidentQuery`, `IncidentPage`, `IncidentQueryRepository`,
  campo `Incident.origin`; integração de docs/README/header/tests globais e verificação.
- `spring-boot-specialist`: `application/incident/**`, `IncidentQueryPersistenceAdapter`,
  controller/form/error/home route, testes H2/MockMvc e adaptação de `Incident` no adapter
  de ingestão. A rodada ajustou presença, samples bounded, gap em ocorrências, status CAS
  por contagem/lastSeen e projeção de confiança.
- `thymeleaf-specialist`: `templates/incidents/{list,fragment,detail}.html`,
  `static/js/incidents.js`, `IncidentsTemplateStructureTest`; depois incluiu presença por
  instância, snapshot oculto de status, severidades e estado inicial.
- `ux-specialist`: rodada inicial somente leitura, sem código; sugeriu hierarquia por
  aplicação, separação saúde/status, foco/pausa, mensagens seguras e layout mobile. Não
  houve revisão final delegada em browser e isso não constitui auditoria WCAG.
- Sem migration, dependência ou package/lock changes. `HomeController` redireciona `/`;
  teste M1 atualizado para o novo contrato, sem remover o comportamento antigo sem teste.

## Verificações executadas

Verificações focadas foram reportadas pelos especialistas (12, 18 e 20 testes nos estágios
de integração/correção); execução final do orquestrador abaixo cobre estado integrado:
- Diagnóstico pós-entrega do usuário encontrou o erro Thymeleaf `application` como nome
  reservado em iterações. Foi renomeado para `targetApp` tanto no `<option>` quanto no
  resumo da seleção; teste estrutural impede a regressão. O primeiro teste de renderização
  com app confundiu request sem seleção com selected app; corrigido para passar UUID. Também
  foi removido markup quebrado no header (lista duplicada/incompleta de navegação, sem relação
  com a exceção reportada). Verificação posterior de `ModuleOneWebAndPersistenceTest` e
  `IncidentsTemplateStructureTest`: 12 testes, BUILD SUCCESS, 0 falhas/erros; abrange listagem
  de app FILES selecionada com fonte `WAITING_FILE` renderizada.
- Apresentação: `node --check monitor/src/main/resources/static/js/incidents.js`; teste
  `IncidentsTemplateStructureTest` passou 2 testes. Busca estrutural sem `th:utext`,
  `innerHTML` ou `localStorage` foi reportada.
- Execução final pré-correção `npm.cmd run build:css; node --check monitor/src/main/resources/static/js/incidents.js; .\mvnw.cmd -B -ntp verify`: CSS e sintaxe JS passaram; reactor BUILD SUCCESS, 6 testes protocol + 33 starter + 128 monitor, 0 falhas/erros e 6 skips por symlink/permissões do ambiente Windows. Empacotado `monitor/target/monitor.jar`. Depois, correção do erro Thymeleaf acima foi coberta por 11 testes direcionados; não foi repetido `verify` integral após a correção de renomeação. Uma tentativa anterior falhou em compilação de teste estrutural por aspas inválidas, corrigidas antes do verify.
- Browser smoke Playwright no JAR local porta 18080: `/` chegou a `/incidents`; dashboard vazio, links de cadastro, CSS/JS locais e fragment parcial renderizaram. Mobile CSS viewport 390x844 teve largura de documento 375 (sem overflow horizontal). Pausar atualizou aria-pressed/feedback e conservou foco. Não houve incidente para testar clipboard, nem fluxo completo de filtro/teclado/negação de clipboard. Console apontou somente 404 de `/favicon.ico`. Não constitui revisão UX especializada nem auditoria WCAG.
- `docker compose --env-file .env.example config` passou; a configuração imprimiu literal placeholder de token do arquivo exemplo (não é segredo real). `docker info` encontrou CLI 29.9.2, mas falhou ao abrir pipe `dockerDesktopLinuxEngine`; Docker build/up, persistência/runtime UID/read-only ficam bloqueados. Tentativa HTTP via Invoke-WebRequest falhou por PowerShell NonInteractive; navegador foi usado para smoke em seguida.
- Workspace não é reconhecido como Git; status/diff não disponíveis.

## Critérios funcionais M5

- [x] Entrada `/` redireciona dashboard; aplicações FILES e STARTER são selecionáveis;
  STARTER não exige arquivo; ausência de seleção não mistura resultados.
- [x] Filtros por app/severidade/status/período UTC, paginação bound, contadores separados,
  ordenação estável e ownership/mismatch no service.
- [x] Detalhe somente projeções sanitizadas; origem FILES/STARTER, samples/policy/flags,
  status e contexto M4 explícitos.
- [x] Status protegido CSRF, PRG, CAS com snapshot de ocorrência e persistência não altera
  count/sample; ingestão/replay permanecem M3.
- [x] Presença por lease/instância e fonte FILES são estados separados; gaps visíveis
  somente quando ocorrências retidas carregam SOURCE_GAP.
- [x] Polling tem controle/pausa no smoke browser; implementação de clipboard oferece
  fallback manual sem endpoint remoto/localStorage/bruto. Sucesso/negado no browser com
  incidente seguem pendentes.
- [ ] Fluxo completo FILES append -> recorrência -> resolver/reabrir -> contexto e STARTER
  ingestão/replay -> contexto não foram exercitados de ponta a ponta neste M5; componentes
  predecessores têm testes próprios, mas aceite combinado permanece pendente.
- [x] Verify completo, build CSS final e smoke básico HTTP/dashboard no JAR/browser.
- [ ] Docker Compose build/up, persistência em container, UID não-root e leitura read-only;
  daemon Docker indisponível.

Checklist funcional MVP: FILES e STARTER locais; consentimento/configuração explícitos;
seleção app; incidentes agrupados e replay distinto; status/auditoria visual; contexto
Markdown limitado sob demanda; revisar manualmente antes de compartilhar. Sem IA automática,
coleta de código-fonte ou garantia universal de sanitização/entrega.

## Limitações e handoff final

- Incidentes persistidos por M3 têm origens mutuamente exclusivas e status; UI consulta
  ambas origens sem inventar `LogSource` para STARTER.
- `LOW_CONFIDENCE` é melhor esforço derivado de campos estruturais ausentes, não valor
  original persistido; README e arquitetura dizem isso.
- Starter buffer é volátil, gap pode perder ocorrência; M5 não altera cursor/pipeline.
- estados FILES operacionais como BACKPRESSURE/PAUSED/LIMIT_REACHED não são expostos por
  serviço M3 consultável hoje; M5 mostra apenas os estados M2 reais, não inventa estado.
- Conteúdo de logs é limitado e revalidado, mas sanitizer é heurístico e prompt injection
  não está universalmente neutralizado; compartilhar exige revisão humana.
- Revisão `domain-learning`: nenhum aprendizado novo comprovado que justifique registro;
  `docs/domain-learnings.md` não foi alterado (DL-001–003 permanecem pertinentes).

M5 encerrado. Próximo trabalho fora do escopo deste módulo.
