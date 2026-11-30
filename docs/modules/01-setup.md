# Módulo 1 — Setup, Docker e estrutura web

Copie todo o bloco abaixo para um novo chat neste workspace.

```text
Atue como engenheiro sênior Java 21/Spring Boot/Thymeleaf/Tailwind/Docker.
Implemente SOMENTE o Módulo 1 do Monitor de Logs & Contexto para IA.
Responda em português. Atue como monitor-orchestrator. Autorizo explicitamente
o uso dos subagentes definidos abaixo para executar este módulo.

OBJETIVO
Entregar uma aplicação local executável com build reprodutível, H2 em arquivo,
Flyway, shell web Thymeleaf/Tailwind e Docker multi-stage. Este módulo não cadastra
aplicações, lê logs, gera incidentes nem exporta contexto.

CONTEXTO E PRÉ-CONDIÇÕES
O produto monitora arquivos de logs Java/Spring, agrupa stack traces, extrai causa
raiz/frame alvo, deduplica, sanitiza e permite copiar Markdown para IA. Não envia
dados a provedores nem lê código-fonte. A implementação é sequencial em 5 módulos.
Leia AGENTS.md, docs/architecture.md e docs/workspace-audit.md. Inspecione os arquivos
reais antes de editar: os documentos são planos, não prova de implementação.
Não confunda .opencode/package.json com o build frontend da aplicação.
Preserve mudanças existentes. Não recrie artefatos já corretos.

STACK E ESTRUTURA
- Java 21, Maven com wrapper versionado, Spring Boot 3.5.x. Consulte fonte oficial
  e fixe patch estável suportado; documente versão e fonte/data. Se não houver patch
  suportado nessa linha, reporte bloqueio e peça decisão antes de trocar a stack.
- Spring MVC, Thymeleaf, Validation, Security, JPA, H2 e Flyway. Não usar SPA/CDN.
- Tailwind CSS 4 com CLI, versões exatas e lockfile root. Sem Node/Maven host no Docker.
- Pacote dev.logcontext.monitor: core/{model,port,incident,sanitization,context},
  application/{target,ingestion,incident,context}, adapter/{in/web,out/filesystem,
  out/persistence,parser/java} e config. Criar apenas estruturas necessárias agora,
  documentar as futuras; não gerar classes/interfaces vazias de todos os módulos.
- core será puro Java, sem Spring/JPA/HTTP/NIO. application coordena; adapter integra.

EXECUÇÃO MULTIAGENTE — RESPONSABILIDADES E ORDEM
1. Preparação pelo monitor-orchestrator: inspecionar workspace, fixar versões,
   dependências, rotas/modelo do shell, paths CSS/jar e propriedades do DB/raízes.
   Criar pom/wrapper e baseline de build compilável antes de liberar trabalho paralelo.
2. Rodada paralela (até 2 especialistas implementando):
   - spring-boot-specialist: aplicação bootstrap, configurações DB/perfis/security,
     V1__baseline.sql, controller GET / e testes Spring/H2/MockMvc. Recebe os nomes
     de templates/view models acordados. Possui arquivos Java, application*.yml,
     V1 e testes backend especificamente atribuídos; não altera pom/Docker/frontend.
   - thymeleaf-specialist: shell/fragments, input.css, package.json root/lockfile,
     static/js mínimo e testes de apresentação atribuídos. Possui templates e
     assets/frontend; não altera controllers/configurações Java ou Docker.
   - monitor-orchestrator: Dockerfile, Compose, .dockerignore, .gitignore e
     .env.example, conforme paths/versionamento acordados. README e docs são seus.
3. Integração: aguardar especialistas, revisar DB/security e binding do shell,
   integrar jar/CSS/Docker e executar build e smoke completos. Depois delegar a
   ux-specialist revisão somente leitura de semântica/teclado/mobile/estados; repassar
   correções delimitadas ao dono da UI e verificar os arquivos modificados.
4. Protocolo obrigatório: antes de cada delegação, informar contratos/assinaturas,
   requisitos cobertos, arquivos exatos permitidos, comandos de teste e saída esperada.
   Somente um agente edita cada arquivo. pom/wrapper, Docker/Compose, dependências
   Java e docs pertencem ao orquestrador; mudanças nesses arquivos são solicitadas
   a ele. Não duplicar tarefas delegadas ou lançar módulos futuros em paralelo.
   Especialistas reportam arquivos, decisões, comandos/resultados e bloqueios;
   não encerram o módulo nem alteram contratos unilateralmente. Builds que escrevem
   target/CSS/lockfile e testes com DB/porta compartilhada são serializados pelo
   orquestrador; testes paralelos só com recursos de saída/dados isolados.
5. Se um agente/ferramenta estiver indisponível, registrar o bloqueio e assumir
   explicitamente sua tarefa; não inventar delegação ou resultado. O orquestrador
   valida os critérios finais e inclui no handoff a divisão real, integração e lacunas.

REQUISITOS FUNCIONAIS/TÉCNICOS
1. Criar pom.xml com Java release 21, versões controladas pelo BOM, jar executável
   finalName=monitor e wrapper. Confirmar compatibilidade H2/Flyway do BOM escolhido.
2. Configuração local: bind 127.0.0.1, DB em diretório de dados configurável;
   perfil docker: bind 0.0.0.0 e DB /data/monitor. ddl-auto=validate,
   open-in-view=false, console H2 desativado, sem AUTO_SERVER ou TCP DB.
3. Criar V1__baseline.sql com marcador mínimo de instalação para provar migração.
   Não criar tabelas de cadastro/incident antecipadamente. Não editar migration aplicada.
4. SecurityFilterChain explicitamente local sem login gerado, CSRF ativo nas mutações,
   headers de segurança e mesma origem; erros não expõem stack trace/configuração.
   Definir validação de Host/Origin coerente com localhost/127.0.0.1 e porta configurável.
5. GET / renderiza shell acessível em português, título do produto, navegação e estado
   inicial informando que cadastro/monitoramento serão implementados nos próximos módulos.
   Fragments header/layout simples, sem Layout Dialect; conteúdo escapado.
6. CSS em src/main/frontend/input.css; package.json root com tailwindcss e
   @tailwindcss/cli 4.x exatos. build:css gera static/css/app.css minificado;
   sources explícitos de templates/JS, classes completas. Criar diretório static/js
   com arquivo mínimo útil, sem lógica de dashboard antecipada. Sem dependência de CDN.
7. Dockerfile em três estágios: Node LTS para npm ci/CSS; Maven JDK21 para
   mvn -B -ntp verify e jar com CSS; JRE21 runtime não-root UID/GID 10001.
   Fixar imagens disponíveis por tags exatas/digest em configuração versionada.
   Runtime contém só JRE/jar, /data pertence ao usuário, ENTRYPOINT exec java -jar.
   Sem -DskipTests; build deve detectar testes falhando. Não instalar Node no runtime.
8. docker-compose.yml: porta 127.0.0.1:${MONITOR_PORT:-8080}:8080; named volume
   monitor-data:/data; duas pastas host de logs montadas read-only em /logs/app-a
   e /logs/app-b, create_host_path=false. Explicar redução para uma pasta.
   Configurar raízes do operador por monitor.allowed-roots (ID/path) para módulo 2.
   read_only no rootfs, tmpfs /tmp, cap_drop ALL, no-new-privileges, limite 768m,
   CPU 1, pids 128 e stop_grace_period 20s. Aplicar modelo em docs/architecture.md.
9. .dockerignore exclui .opencode, node_modules, target, logs, DB, .env e segredos,
   mas inclui .mvn/wrapper. .gitignore root e .env.example sem dados reais.
   Documentar paths Windows/Linux e permissões de leitura UID 10001; UI futura usará
   caminhos container, não host. Não rodar como root para contornar permissões.
10. README com comandos Docker Compose, execução host opcional, localização do DB,
    backup com aplicação parada, CSS offline após build e troubleshooting de mounts.
    Não criar healthcheck com executável ausente. Actuator, se usado, só health sem detalhes.

CRITÉRIOS DE ACEITE
- Clone/workspace limpo constrói e inicia via Docker sem Java/Node/Maven host.
- GET / retorna 200 e CSS local estiliza a tela; nenhuma chamada CDN ou frontend SPA.
- Flyway aplica V1 e H2 usa arquivo persistido; stop/start preserva o marcador.
- Runtime não-root, sem node/npm/mvn; /logs e rootfs não graváveis; /data gravável.
- Porta publicada somente loopback; CSRF não desabilitado; console H2 indisponível.
- Nenhum domínio de cadastro/ingestão/exportação foi implementado antecipadamente.

TESTES E VERIFICAÇÕES MÍNIMAS
- Teste Spring de contexto/perfil de teste e integração Flyway/H2 em diretório temporário.
- MockMvc: GET / e CSS/headers; teste efetivo de rejeição de POST sem CSRF usando
  endpoint de fixture apenas em teste, sem adicionar mutação artificial na produção.
- Renderização HTML: título, links locais, sem th:utext para conteúdo de usuário.
- Executar ./mvnw verify (Windows: .\mvnw.cmd verify) se host possuir JDK;
  alternativamente evidenciar mvn verify na etapa Docker, sem alegar comando host.
- docker compose config, docker compose build, docker compose up -d;
  GET via localhost, stop/start persistência, UID e ausência de ferramentas runtime,
  tentativa de escrita negada no mount usando recurso realmente disponível na imagem.
- Sem Docker/daemon, executar verificações possíveis e reportar bloqueio; não declarar
  aceites de container comprovados. Não atribuir êxito a scanner não executado.

ENTREGA E HANDOFF
Antes da entrega, aplique a skill domain-learning para uma revisão curta de
aprendizados comprovados, sem subagente adicional. O orquestrador é o único editor
de docs/domain-learnings.md: registre só conhecimento novo importante que evite
erro/decisão futura; não copie requisitos ou handoff. Concluir que não houve
aprendizado novo é um resultado válido e não exige editar a memória.
Durante o trabalho, consulte registros apenas em regra complexa ou erro recorrente.
No handoff, indique IDs adicionados/atualizados ou ausência de aprendizado novo.
Atualize docs/architecture.md em caso de decisão deliberada. Crie
docs/handoff/01-setup.md com versões exatas, arquivos, comandos/resultados, migrations,
configuração DB/security/raízes, contrato do shell e bloqueios. Liste como o módulo 2
deve acrescentar cadastro sem substituir build, CSS, security ou migração existentes.
Finalize com resumo objetivo e estado de cada critério de aceite. Pare após o módulo 1.
```
