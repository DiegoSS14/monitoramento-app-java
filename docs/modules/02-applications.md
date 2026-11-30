# Módulo 2 — Cadastro e seleção das aplicações alvo

Copie todo o bloco abaixo para um novo chat neste workspace.

```text
Atue como engenheiro sênior Java 21/Spring MVC/Thymeleaf. Implemente SOMENTE o
Módulo 2 do Monitor de Logs & Contexto para IA. Responda em português e atue como
monitor-orchestrator. Autorizo explicitamente os subagentes definidos abaixo.

OBJETIVO
Cadastrar, editar, habilitar/desabilitar e selecionar aplicações alvo e suas fontes
de log, com persistência H2 e validação segura de caminhos. Não iniciar tail/watch,
parser, deduplicação, sanitizador de logs ou dashboard de incidentes neste módulo.

CONTEXTO/PREDECESSOR
Produto local Java/Spring: acompanhar arquivos, agrupar stack traces, causa raiz,
frame basePackage, deduplicação, sanitização e Markdown para IA sem envio automático.
Stack: Java 21, Maven, Boot 3.5.x fixado, MVC, Thymeleaf, Tailwind 4 CLI, JPA/H2/Flyway,
Security com CSRF, Docker multi-stage não-root com DB /data e logs read-only.
Leia AGENTS.md, docs/architecture.md, docs/handoff/01-setup.md e os arquivos reais.
Verifique M1 executável: pom/wrapper, Dockerfile/Compose, package.json root/lock,
shell GET /, fragments, CSS, configurações e V1__baseline.sql. Preserve versões,
security, bind loopback, build e schema. Se faltar dependência material, reporte
bloqueio; não implemente todo o predecessor silenciosamente.
Pacote dev.logcontext.monitor; core puro sem Spring/JPA/HTTP/NIO; application
coordena casos de uso; adaptadores filesystem/persistence/web traduzem infraestrutura.

CONTRATOS A CRIAR (nomes pretendidos; registrar assinaturas reais no handoff)
- core.model.MonitoredApplication: UUID, name, basePackage, parserId=java-spring,
  enabled, createdAt/updatedAt, version. LogSource: UUID, applicationId,
  FILE/DIRECTORY, rootId, relativePath, initialPosition END/BEGINNING e revisão.
- AllowedLogRoot é configuração de operador (ID/path), não entidade editável na UI.
- core.port.MonitoredApplicationRepository e LogSourceAccess sem tipos Spring/NIO.
- application.target: casos de uso cadastro/edição/habilitação/consulta.
- adapter.out.filesystem: implementação segura de validação de fontes; não watcher.
- adapter.out.persistence: entidades/mapeadores/repositories Spring Data separados
  do core; adapter.in.web: forms/view models/controllers.
- V2__monitored_applications.sql com tabelas, FKs, unicidade e versionamento.

EXECUÇÃO MULTIAGENTE — RESPONSABILIDADES E ORDEM
1. monitor-orchestrator inspeciona M1 e define/cria os modelos/portas compartilhados,
   assinaturas dos casos de uso, forms/view models, nomes de views, estados de fonte,
   rotas, códigos de erro e revisão. Combinar modelo de erros/binding antes da UI.
2. Rodada paralela (até 2 especialistas implementando):
   - spring-boot-specialist: application.target, adapters filesystem/persistence,
     controllers/forms/mapeadores web de cadastro, V2 e testes unitários/filesystem/
     H2/MockMvc. Possui os arquivos Java e V2 atribuídos; não altera templates/assets.
   - thymeleaf-specialist: templates applications/fragments atribuídos e JS de
     fontes/formulários, usando contratos acordados; testes de renderização atribuídos.
     Possui esses templates/assets; não altera Java, migrations ou package/lockfile.
   - monitor-orchestrator: contratos core e alterações globais indispensáveis em
     build/configuração/README/docs; acompanha bloqueios e não duplica implementação.
3. Após integrar backend e UI, ux-specialist faz revisão somente leitura do fluxo,
   labels/erros, teclado, estados vazios e orientação de paths container. Orquestrador
   encaminha ajustes aos respectivos donos, revisa acesso seguro e executa fluxo
   cadastro->persistência->restart, CSRF e critérios de aceite.
4. Cada delegação informa contexto, contratos reais, requisitos, lista exata de arquivos
   permitidos, testes e retorno com arquivos/decisões/comandos/resultados/bloqueios.
   Um dono por arquivo; contratos, pom/dependências, configuração compartilhada,
   Docker/Compose e docs sob responsabilidade do orquestrador. Backend é único dono
   de V2; qualquer migration adicional exige coordenação prévia de nome/ordem.
   Não alterar contratos unilateralmente nem executar módulos futuros em paralelo.
   Serializar builds/CSS/lockfile e testes que compartilhem target, DB ou porta;
   paralelizar testes apenas com recursos isolados. Não repetir tarefa já delegada.
5. Agente indisponível: registrar e assumir sua tarefa explicitamente. A conclusão
   depende da integração e verificação pelo orquestrador, não do resumo dos agentes.
   Handoff inclui responsabilidades reais, interfaces integradas e lacunas remanescentes.

REGRAS FUNCIONAIS
1. Nome 1–80 caracteres sem controles; basePackage obrigatório com segmentos Java
   completos, sem wildcard, URL ou prefixo ambíguo. Name pode repetir: UUID é identidade.
2. Pelo menos uma fonte, até 10 por aplicação; até 20 aplicações cadastradas e 10
   habilitadas. parserId somente java-spring no MVP, mas modelo não é enum fechado
   a linguagens. Não implementar adaptador futuro.
3. Fonte escolhe raiz permitida rootId e caminho relativo; file exige .log regular,
   directory significa descoberta não recursiva de *.log no módulo 3. initialPosition
   default END; BEGINNING exige seleção explícita e explica leitura histórica.
4. Raízes monitor.allowed-roots configuradas pelo operador, em Docker /logs/app-a
   e /logs/app-b; nenhum formulário cria/edita raiz ou explora filesystem externo.
5. Rejeitar absoluto, .., NUL, symlink em qualquer componente, arquivo não regular,
   extensão inválida e caminho que escapa da raiz. Verificar raiz real e fronteiras,
   não simples startsWith string. Usar NOFOLLOW_LINKS; preparar revalidação em cada
   abertura futura. SecureDirectoryStream onde possível; documentar TOCTOU residual
   e comportamento fechado para troca/instabilidade no fallback.
6. Fonte inexistente sob raiz válida pode ser salva como WAITING_FILE. Falha de
   permissão gera estado seguro UNREADABLE. Raiz inexistente/inválida impede cadastro.
   Mensagens não mostram stack trace/caminho host ou valor da entrada inválida.
7. Evitar duplicata de fonte na mesma aplicação (tipo + raiz + path normalizado).
   Definir revisão para mudança de basePackage/parser/fontes. Como ainda não há leitor,
   documentar que M3 bloqueará alteração estrutural habilitada e exigirá pausa.
8. Habilitar/desabilitar preserva histórico futuro e configuração. Não oferecer
   exclusão no MVP. version otimista protege edição concorrente com conflito seguro.
9. Seleção por applicationId em link/query string, validada no servidor; não depender
   de localStorage como autoridade. Após salvar, PRG leva à aplicação selecionada.
10. UI Tailwind/Thymeleaf: lista, novo/editar, fontes dinâmicas com JS mínimo opcional,
    labels/erros associados, valores preservados em falha, estado sem aplicações e
    instrução explícita sobre paths do container. th:text, CSRF em todos os POSTs.

ROTAS
GET /applications, /applications/new, /applications/{id}/edit.
POST /applications, /applications/{id}, /applications/{id}/enabled.
GET não muda estado; mutações usam CSRF e PRG. UUID inválido=400, inexistente=404,
conflito de versão=409 ou tela segura equivalente documentada. Form binding permite
somente campos previstos, não expõe entidade JPA. Paths são metadados locais de
configuração, não payloads de log nem conteúdo de exportação.

CRITÉRIOS DE ACEITE
- Cadastro com arquivo e pasta válidos persiste e reaparece após reiniciar.
- Seleção/edição/habilitação funcionam; filtros futuros poderão usar o mesmo UUID.
- Validação de pacote, limites, fontes duplicadas e traversal é observável na UI.
- Fontes ausentes têm estado claro sem leitura em background.
- DB contém só metadados de cadastro; nenhum conteúdo de log foi lido/persistido.
- Fontes só estão sob raízes permitidas; nenhuma rota revela filesystem externo.
- M1 permanece executável no Docker, com CSS local, CSRF e migrações Flyway.

TESTES MÍNIMOS
- Unitários: basePackage, nome, limites, source uniqueness, revisões e estados.
- Filesystem temporário: arquivo regular, pasta, ausente, absoluto, .., prefixo de
  diretório parecido, symlink de arquivo/ancestral/raiz e permissão quando plataforma
  suportar. Reportar teste skipped e razão se criação de symlink não for autorizada.
- JPA/H2/Flyway reais: round-trip, FK, unicidade e conflito otimista.
- MockMvc: cadastrar com CSRF, negar sem CSRF, GET/PRG/validação, UUID inválido e 404;
  strings XSS sintéticas escapadas. Verificar erro sem caminho host/stack trace.
- Build verify existente e smoke Docker do cadastro/persistência se disponível.
  Reportar comandos/resultados reais e bloqueios, sem alegar sucesso não observado.

ENTREGA
Antes da entrega, aplique a skill domain-learning para uma revisão curta de
aprendizados comprovados, sem subagente adicional. O orquestrador é o único editor
de docs/domain-learnings.md: registre só conhecimento novo importante que evite
erro/decisão futura; não copie requisitos ou handoff. Concluir que não houve
aprendizado novo é um resultado válido e não exige editar a memória.
Durante o trabalho, consulte registros apenas em regra complexa ou erro recorrente.
No handoff, indique IDs adicionados/atualizados ou ausência de aprendizado novo.
Atualize contratos relevantes em docs/architecture.md e crie
docs/handoff/02-applications.md: arquivos/assinaturas, schema V2, limites,
configuração de raízes, política de paths, revisão de fontes, testes e limitações.
Explique como M3 consumirá LogSourceAccess/repositório sem reimplementar cadastro.
Pare após M2; não iniciar workers de ingestão.
```
