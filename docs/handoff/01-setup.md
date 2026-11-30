# Handoff — Módulo 1: Setup

## Estado e escopo

Módulo 1 implementado: build Maven executável, shell Thymeleaf/Tailwind, segurança
local, banco H2 em arquivo, baseline Flyway e infraestrutura Compose. Não há cadastro
de aplicações/fontes, leitor de logs, incidentes, parser ou exportação de contexto.

O workspace de entrada continha documentação e configuração do OpenCode, sem app,
POM, wrapper, Docker ou repositório Git. `docs/workspace-audit.md` descrevia corretamente
essa situação. `.opencode/package.json` e seu lockfile foram preservados; o build CSS
foi criado na raiz.

## Versões e fontes consultadas

- Java: release 21; execução local observada OpenJDK 21.0.1.
- Maven Wrapper: 3.3.4, distribuição Maven 3.9.11 via Maven Central, SHA-512
  configurado em `.mvn/wrapper/maven-wrapper.properties`.
- Spring Boot: **3.5.16**, BOM e parent no `pom.xml`. Documentação oficial consultada
  em 27/11/2026: [System Requirements 3.5](https://docs.spring.io/spring-boot/3.5/system-requirements.html)
  lista 3.5.16 como versão estável suportada e informa compatibilidade com Java 21;
  [Spring Boot project](https://spring.io/projects/spring-boot) apresenta releases
  e suporte.
- Flyway 11.7.2 e H2 2.3.232 são versões administradas pelo BOM Boot 3.5.16. A
  compatibilidade foi validada executando Flyway contra H2 em teste; nessa linha o
  suporte a H2 é fornecido por `flyway-core`, e `flyway-database-h2` não é gerenciado
  pelo BOM (tentativa sem versão foi rejeitada pelo Maven e removida).
- Tailwind `tailwindcss` e `@tailwindcss/cli` 4.3.5, versões exatas no `package.json`
  e lockfile root.
- Tags de imagem consultadas no Docker Hub em 27/11/2026 e fixadas em Compose e
  `.env.example`: Node `22.21.1-bookworm-slim`, Maven
  `3.9.11-eclipse-temurin-21`, JRE `eclipse-temurin:21.0.8_9-jre-noble`.

## Arquivos principais

- Build: `pom.xml`, `mvnw`, `mvnw.cmd`, `.mvn/wrapper/maven-wrapper.properties`.
- App e shell: `MonitorApplication`, `HomeController`, templates em
  `src/main/resources/templates/` e JS em `src/main/resources/static/js/app.js`.
- CSS: fonte Tailwind em `src/main/resources/static/css/input.css`, saída minificada
  em `src/main/resources/static/css/app.css`. A fonte é excluída do JAR pelo Maven;
  somente o CSS compilado é servido. `@source` aponta explicitamente para templates
  e JS. `package.json` e `package-lock.json` root são exclusivos do CSS, distintos de
  `.opencode/package.json`.
- Configuração: `application.yml`, `application-docker.yml`, classes sob
  `src/main/java/dev/logcontext/monitor/config/`.
- Migration: `src/main/resources/db/migration/V1__baseline.sql` cria somente
  `monitor_installation(installation_key, marker)` e insere `baseline` /
  `monitor-installation-v1`.
- Testes: `ModuleOneWebAndPersistenceTest` e `HomeTemplateStructureTest`.
- Infra/docs: `Dockerfile`, `docker-compose.yml`, `.dockerignore`, `.gitignore`,
  `.env.example`, `README.md`, `docs/architecture.md`.

## Banco e segurança

- Local: `server.address=127.0.0.1`, porta `${MONITOR_PORT:8080}`, H2 em
  `jdbc:h2:file:${MONITOR_DATA_DIR:./data}/monitor;DB_CLOSE_ON_EXIT=FALSE`.
- Docker: profile `docker`, bind `0.0.0.0`, H2 `/data/monitor`; `/data` pertence a
  UID/GID 10001. `ddl-auto=validate`, `open-in-view=false`, Flyway ativo e console H2
  desativado. Não usa `AUTO_SERVER` ou TCP H2.
- `SecurityFilterChain` permite as rotas da aplicação sem formulário/basic login;
  CSRF default continua ativo. `UserDetailsService` explícito impede senha gerada pelo
  Boot. Host exige `localhost` ou `127.0.0.1`, com porta correspondente; mutations
  com Origin exigem HTTP same-origin no loopback. Headers incluem CSP self, deny de
  frames, nosniff, referrer policy e permissions policy. Erros têm corpo genérico.
- Raízes futuras ligam via `monitor.allowed-roots` como lista de objetos `{id,path}`.
  Compose fornece `app-a -> /logs/app-a` e `app-b -> /logs/app-b` usando nomes de
  ambiente gerados pelo binding relaxed do Spring (`MONITOR_ALLOWED_ROOTS_0_*`).
  Nenhum acesso filesystem está implementado neste módulo.

## Contrato do shell

- `GET /` retorna view `home`, atributo fixo `pageTitle` e sem conteúdo de domínio.
- Fragments: `fragments/layout.html`, `fragments/header.html`; links internos/âncoras
  locais, CSS `/css/app.css`, JS `/js/app.js`; HTML em português, escaping Thymeleaf,
  skip link, foco visível, responsividade e estado inicial informando que cadastro e
  monitoramento virão nos próximos módulos.
- Não há chamadas CDN, SPA ou biblioteca de layout.

## Docker e operação

Compose publica `127.0.0.1:${MONITOR_PORT:-8080}:8080`, usa volume nomeado
`monitor-data:/data`, logs bind-mounted read-only com `create_host_path: false`,
rootfs read-only, `/tmp` tmpfs, capabilities removidas, `no-new-privileges`, memória
768 MiB, CPU 1, limite 128 PIDs e grace period 20 s. Runtime não-root 10001 e imagem
com só JRE/jar. As duas pastas de logs podem ser reduzidas a uma removendo o segundo
mount e `MONITOR_ALLOWED_ROOTS_1_*`. Paths cadastrados futuramente são de contêiner
(`/logs/app-a/...`), não paths host. Os diretórios do host precisam existir e permitir
leitura/travessia a UID/GID 10001; não usar root para contornar permissões.

README documenta Windows (`D:/logs/app-a`) e Linux (`/home/usuario/logs/app-a`), backup
H2 com serviço parado, build CSS e troubleshooting de mounts.

## Divisão de trabalho e integração

- Orquestrador: inspecionou workspace e documentação, fixou Boot 3.5.16 e dependências,
  criou POM/wrapper e classe bootstrap antes de delegar; implementou Docker/Compose,
  ignore files, env example, README e documentação; corrigiu integração do wrapper,
  ajustou CSS para `resources/static`, coordenou build e smoke.
- `spring-boot-specialist`: criou controller, propriedades, configuração Host/Origin,
  security, tratamento de erros, profile/test endpoint e migration; criou testes
  Spring/H2/MockMvc. Orquestrador revisou os arquivos, evitou senha gerada e exigiu
  porta explícita quando URL Host inclui porta.
- `thymeleaf-specialist`: criou templates/fragments, input Tailwind, package e
  lockfile, JS mínimo e teste estrutural. Orquestrador completou lockfile com npm,
  alterou script para funcionar no Windows e transferiu o input para resources/static.
- `ux-specialist`: revisão somente leitura apontou contraste de foco do skip link,
  estilo do destino e semântica de região viva estática. Dono de UI aplicou correções;
  o teste estrutural foi atualizado pelo orquestrador.
- Arquivos de cada escopo foram integrados sem ownership sobreposto. Nenhum trabalho
  dos módulos 2–5 foi iniciado.

## Comandos e resultados observados

- `mvn -B -ntp verify` antes de código: falhou por ausência de main; serviu para
  confirmar compilabilidade básica do POM após adicionar bootstrap.
- `npm.cmd ci`: primeiro falhou por lockfile incompleto; depois da geração coordenada
  completou, com 28 pacotes adicionados e auditoria npm reportando 0 vulnerabilidades
  (isso não equivale a auditoria de segurança abrangente).
- `npm.cmd run build:css`: sucesso Tailwind 4.3.5, saída `app.css` minificada.
- `npm.cmd ci; npm.cmd run build:css; .\mvnw.cmd -B -ntp verify`: sucesso; 7 testes,
  0 falhas/erros/skips. Testes observaram execução Flyway V1 em H2 arquivo temporário,
  marcador, GET, CSS, headers, CSRF, Host e Origin.
- `docker compose --env-file .env.example config`: sucesso; confirmou publicação
  loopback, tags, raízes, mounts read-only e limites. A resolução usa as pastas-exemplo
  `D:/logs/app-a` e `D:/logs/app-b`; configuração não cria as pastas.
- Smoke com jar local: `GET /` 200, título escapado e stylesheet local; `GET
  /css/app.css` 200; CSP/headers presentes; Host inválido 400; sem URLs externas ativas.
  `jar tf target/monitor.jar` confirmou CSS compilado incluído e `input.css` excluído.
- O Docker CLI está instalado, mas `docker info` falhou ao conectar ao
  `dockerDesktopLinuxEngine` (daemon ausente). Por isso `docker compose build`, `up`,
  restart/marker persistente, UID runtime e tentativa de escrita em `/logs` não foram
  executados nem são aceites comprovados.
- Workspace não é repositório Git; `git status/diff` não aplicáveis.

## Aceites e lacunas

| Critério | Estado |
| --- | --- |
| Build Java 21, jar `monitor`, wrapper | **Comprovado localmente** (`.\mvnw.cmd verify`) |
| CSS local e GET 200 sem CDN/SPA | **Comprovado** por build CSS, testes MockMvc e smoke do jar |
| Flyway V1 + H2 arquivo e marcador | **Comprovado em teste H2 temporário**; persistência stop/start do container pendente |
| Imagem multi-stage, runtime não-root/minimal, mounts read-only, `/data` gravável | **Implementado/configurado, não comprovado em container** por daemon indisponível |
| Porta loopback, CSRF ativo, console H2 inacessível | **Configuração/MockMvc/Compose verificados**; console desabilitado por configuração |
| Sem domínio de módulos futuros | **Comprovado por inspeção**: somente migration baseline e shell |

## Instrução para o Módulo 2

Acrescente cadastro de aplicações/fontes em novas classes, templates e migration
`V2__...`; não substitua o POM, wrapper, lockfile/build CSS, base Tailwind, `SecurityFilterChain`,
CSRF, validação Host/Origin, configuração Flyway/H2 ou V1 aplicada. Configure roots do
operador em `monitor.allowed-roots`; cadastro deve referenciar IDs/caminhos relativos
de contêiner e não pode abrir leitura de arquivos, que pertence ao módulo seguinte.
