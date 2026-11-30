# Handoff — Módulo 2: aplicações e fontes

## Estado entregue

M2 implementa cadastro, edição, habilitação/desabilitação, seleção e persistência H2
de aplicações e fontes. Não inicia watcher, tail, parser, ingestão, deduplicação,
sanitização ou dashboard de incidentes. O adaptador filesystem valida metadados de
caminho; não abre nem enumera conteúdo de logs.

M1 foi inspecionado antes da implementação: Boot 3.5.16/Java 21, Maven wrapper, CSS
Tailwind local, MVC/Thymeleaf, Security com CSRF e verificação Host/Origin, H2 em
arquivo, Flyway V1, Docker multi-stage e raízes de operador já existem. POM, versões,
wrapper, Docker/Compose, configuração Security/H2, YAML e V1 foram preservados. O
smoke de Docker não foi executado porque `docker info` não conseguiu conectar ao pipe
`dockerDesktopLinuxEngine` (daemon indisponível).

## Contratos reais

- `core.model.MonitoredApplication(UUID id, String name, String basePackage,
  String parserId, boolean enabled, Instant createdAt, Instant updatedAt, long version,
  long configurationRevision, List<LogSource> sources)`; `JAVA_SPRING_PARSER_ID` é
  `java-spring`; limites 20 aplicações, 10 habilitadas, 10 fontes.
- `core.model.LogSource(UUID id, UUID applicationId, SourceType type, String rootId,
  String relativePath, InitialPosition initialPosition, SourceState state,
  boolean configured, long revision)`. `configured=false` marca fonte arquivada,
  retida para preservar o UUID futuro de origem/checkpoint.
- `SourceType`: `FILE`, `DIRECTORY`; `InitialPosition`: `END`, `BEGINNING`; `SourceState`:
  `READY`, `WAITING_FILE`, `UNREADABLE`.
- `ApplicationValidation.isValidName(String)` valida nome sem controles, 1–80
  caracteres; `isValidBasePackage(String)` valida segmentos identificadores Java,
  exclui keywords e limita a 255 caracteres.
- `core.model.AllowedLogRoot(String id, String displayPath)` é apenas configuração de
  operador. O display enviado à web é alias com o ID, nunca o path real/canônico.
- `core.port.MonitoredApplicationRepository`: `findAll()`, `findById(UUID)`, `count()`,
  `countEnabled()`, `save(MonitoredApplication)`.
- `core.port.LogSourceAccess`: `allowedRoots()` e
  `validate(SourceType, String rootId, String relativePath)` retornando
  `SourceValidation(SourceState state)`. O contrato não contém Spring, JPA ou NIO e
  não oferece abertura de stream.
- `TargetApplicationUseCases`: `listApplications()`, `findApplication(UUID)`,
  `create(CreateApplication)`, `update(UUID, UpdateApplication)`,
  `setEnabled(UUID, boolean, long expectedVersion)`. Comandos possuem name,
  basePackage, parserId, fontes e versão esperada para edição. `SourceInput` contém
  type/rootId/relativePath/initialPosition/initialPositionExplicit.
- Erros seguros em `TargetErrorCode`, encapsulados por
  `TargetApplicationException.code()`: limites, campos/parser/fontes/raiz inválidos,
  fonte duplicada, não encontrado e conflito `VERSION_CONFLICT`.

## Persistência V2

`V2__monitored_applications.sql` cria:

- `monitored_application`: UUID PK, nome, base package, parser ID, enabled, timestamps,
  `version` (optimistic locking) e `configuration_revision`.
- `log_source`: UUID PK, FK `application_id`, tipo, root ID, caminho relativo,
  posição inicial, estado, `configured` (default true) e revisão; unicidade por
  aplicação/tipo/raiz/caminho, checks para enumerações e revisão positiva.
- Índices para enabled e relação application/source.

Entities JPA (`MonitoredApplicationEntity`, `LogSourceEntity`), Spring Data repositories
e `MonitoredApplicationPersistenceAdapter` são separados do core. Não existem colunas
ou payloads de conteúdo de log. Remover fonte da configuração muda `configured=false`
e incrementa revisão; não deleta row. Reapresentar explicitamente uma fonte arquivada
reativa seu UUID com nova revisão. O controller filtra arquivadas em lista/formulário.

## Regras e caminhos

- Cadastro exige nome, pacote Java válido, parser `java-spring`, uma fonte ou mais.
  Name pode repetir; identidade é UUID. Limites são aplicados no serviço.
- Caminho relativo tem limite de 1024 caracteres, barra invertida é normalizada,
  rejeita absoluto, drive Windows, NUL e segmento `..`; duplicata considera tipo,
  rootId e caminho normalizado.
- `FILE` requer `.log` sem distinção de caixa, inclusive para fonte inexistente;
  arquivo existente deve ser regular. `DIRECTORY` exige diretório existente. Alvo
  ausente sob raiz válida resulta `WAITING_FILE`; permissão detectável resulta
  `UNREADABLE`. Não há descoberta de arquivos em diretórios nesta fase.
- Raiz deve ser absoluta, diretório existente, validada sem symlink nos componentes.
  Cada componente de fonte é verificado com `NOFOLLOW_LINKS`, atributos e fronteira
  entre `Path`s reais (não comparação de prefixo string). Raiz inválida impede o
  cadastro. Mensagens não refletem entrada inválida, stack trace ou path host.
- `monitor.allowed-roots` vem da configuração do operador (`id`, `path`), não de UI.
  Compose M1 fornece `app-a -> /logs/app-a`, `app-b -> /logs/app-b`; caminhos no
  formulário são relativos ao ID selecionado e não incluem diretório host. A UI não
  apresenta nem devolve caminho canônico; sem roots exibe orientação para operador.
- `END` é padrão. `BEGINNING` requer confirmação explícita, explica leitura histórica
  futura e não provoca leitura agora.
- Estado `READY` indica somente validação de configuração/permissão, não atividade de
  leitura. Todos os formulários de mutação mantêm CSRF; binding do formulário tem
  allowlist explícita. Edição usa `version` esperado e `@Version`; conflito é
  mensagem segura. Não existe exclusão de aplicação.
- `configurationRevision` começa em 1 e aumenta para mudança de basePackage/parser,
  inclusão/remoção/reativação/posição de fontes; mudança apenas do nome não a altera.
  Cada fonte começa em revisão 1; mudança, arquivamento e reativação incrementam.
  M2 permite edição estrutural de aplicação habilitada enquanto ainda não há reader.
  M3 deverá bloquear alteração estrutural enquanto enabled e exigir pausa.
- Fallback filesystem não usa `SecureDirectoryStream` (não portável no provider
  validado). Há residual TOCTOU entre validação e futura abertura. O consumidor M3
  deverá revalidar imediatamente antes de abrir, usar `NOFOLLOW_LINKS`, verificar
  raiz/fronteira/componentes e falhar fechado em troca/instabilidade; M2 não expõe
  operação que abra stream.

## Web

Rotas reais:

- `GET /applications` lista; opcional `applicationId` é UUID convertido e conferido
  contra servidor; inexistente retorna 404. Sem seleção não é criado estado cliente.
- `GET /applications/new`, `GET /applications/{id}/edit`.
- `POST /applications`, `POST /applications/{id}`,
  `POST /applications/{id}/enabled`; mutações usam CSRF e redirect PRG. Após create/
  update/habilitação, redirect conserva seleção em `applicationId`.
- UUID malformado retorna 400 seguro; aplicação inexistente retorna 404 seguro;
  conflitos de versão são mostrados como erro seguro no formulário/lista.

Views `applications/list` e `applications/form`, forms/view model `ApplicationForm`
sem bind de entidade JPA. Templates usam `th:text`/`th:field`, sem `th:utext`; erros
field/global ficam associados aos controles. JS mínimo adiciona/remove fonte de 1 a
10, reindexa nomes e IDs, mantém foco e exige pelo menos uma linha. Controles dinâmicos
ficam ocultos se JS não iniciar; texto explica que quantidade dinâmica requer JS.

## Arquivos

- Core: `core/model/{MonitoredApplication,LogSource,AllowedLogRoot,SourceType,
  InitialPosition,SourceState,ApplicationValidation}.java`; `core/port/
  {MonitoredApplicationRepository,LogSourceAccess}.java`.
- Casos de uso: `application/target/{TargetApplicationUseCases,
  TargetApplicationService,TargetApplicationException,TargetErrorCode}.java`.
- Adaptadores: `adapter/out/filesystem/AllowedRootLogSourceAccess.java`;
  `adapter/out/persistence/{MonitoredApplicationEntity,LogSourceEntity,
  SpringDataMonitoredApplicationRepository,SpringDataLogSourceRepository,
  MonitoredApplicationPersistenceAdapter}.java`;
  `adapter/in/web/{ApplicationsController,ApplicationForm,
  ApplicationExceptionHandler}.java`.
- Migração: `src/main/resources/db/migration/V2__monitored_applications.sql`.
- Views/assets: `templates/applications/{list,form}.html`,
  `templates/fragments/header.html`, `templates/home.html`,
  `static/js/applications.js`. CSS input e dependências não precisaram de alteração;
  CSS gerado com o script M1.
- Testes: `TargetApplicationServiceTest`, `AllowedRootLogSourceAccessTest`,
  `MonitoredApplicationPersistenceAdapterTest`, `MonitoredApplicationFileRestartTest`,
  `ApplicationsControllerTest`, `ApplicationsControllerValidationTest`,
  `ApplicationsTemplateStructureTest`, ajuste de expectativa M1 em
  `HomeTemplateStructureTest`.
- Documentação: `docs/architecture.md`, `README.md`, este handoff.

## Divisão efetiva e revisão UX

- Orquestrador definiu os contratos core e ownership antes da rodada paralela, integrou
  código e ajustou arquitetura/README/handoff. Também corrigiu a validação de segmentos
  de pacote Java para rejeitar keywords, com teste.
- `spring-boot-specialist` implementou serviço, adapters filesystem/persistence/web,
  migration e testes. Ajustou alias de root sem path host, erros por campo, limite de
  path, symlink assumptions, allowlist de binding, fonte arquivada, validação da
  extensão antes de tratar arquivo ausente e teste de restart H2 arquivo.
- `thymeleaf-specialist` implementou templates/assets e testes de renderização. UX
  revisão estática somente leitura apontou path host exposto em `displayPath`, controles
  dinâmicos sem-JS, remoção da última linha, associação de erro, roots vazias e nomes
  acessíveis repetidos; ajustes foram encaminhados e aplicados. MockMvc revelou uso
  de `application` como nome reservado Thymeleaf; loop foi renomeado para `targetApp`.
- Não houve alterações em dependências/build/Docker/Compose/security. Ownership dos
  arquivos foi mantido por agente.

## Verificações observadas

- `npm.cmd run build:css`: sucesso Tailwind 4.3.5 após adicionar classes nos templates.
- `node --check src/main/resources/static/js/applications.js`: sucesso reportado pelo
  especialista de UI após ajustes.
- `mvn '-Dtest=MonitoredApplicationFileRestartTest' test`: BUILD SUCCESS, 1 teste;
  confirmou fechamento e reabertura de dois contextos no mesmo H2 arquivo temporário.
- `npm.cmd run build:css; node --check src/main/resources/static/js/applications.js; .\mvnw.cmd -B -ntp verify`:
  CSS e sintaxe JS passaram; `verify` terminou BUILD SUCCESS com 35 testes, 0 falhas,
  0 erros, 3 skipped. Inclui Flyway V1+V2/H2, MockMvc GET/POST/
  PRG/CSRF/UUID/404/renderização real/lista e edição, binding allowlist/checkbox,
  JPA FK/unicidade/optimistic lock/arquivamento, regras e validação filesystem.
- Três testes de symlink foram skipped por `FileSystemException` no provider/conta
  Windows atual. Não significam validação bem-sucedida nesses casos; devem executar em
  ambiente que autorize criar symlinks.
- `docker info`: cliente disponível, daemon `dockerDesktopLinuxEngine` indisponível.
  Portanto não foram executados `docker compose build/up`, smoke no contêiner nem
  persistência stop/start do Docker. Persistência de reinício foi comprovada somente
  por teste H2 em arquivo temporário.
- Workspace não é repositório Git; status/diff não aplicáveis.

## Consumo pelo Módulo 3 e limites

M3 injeta `TargetApplicationUseCases`/`MonitoredApplicationRepository` para listar
aplicações habilitadas e obter `LogSource`s configuradas, sem reimplementar cadastro,
binding ou validação administrativa. Deve ignorar fontes `configured=false`, respeitar
UUID estável e `revision` da fonte/configuração em checkpoints/replay, e consumir
`LogSourceAccess` para validar a raiz e revalidar fonte no instante da abertura. Hoje
`LogSourceAccess` valida somente: será necessário estender porta/adaptador de forma
coordenada para uma API de abertura segura (sem deixar NIO atravessar core), implementar
read-only e observar limites de bytes/memória. Não persistir conteúdo bruto; M3 precisa
introduzir sanitização conservadora antes de persistir qualquer evento. Roots são
configuração externa ao banco, então montagem/permissão ausente deve falhar fechado.

Aprendizado de domínio: nenhum novo registro; as decisões relevantes já estão nos
contratos de arquitetura e nos testes deste módulo.
