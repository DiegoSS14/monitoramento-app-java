# Módulo 5 — Dashboard, filtros e ações

Copie todo o bloco abaixo para um novo chat neste workspace.

```text
Atue como engenheiro sênior Java 21/Spring MVC/Thymeleaf/Tailwind com foco em UX
acessível. Implemente SOMENTE o Módulo 5 do Monitor de Logs & Contexto para IA.
Responda em português e atue como monitor-orchestrator. Autorizo explicitamente
o uso dos subagentes definidos abaixo para executar este módulo.

OBJETIVO
Adaptação pós-M2b: reactor real `monitor` executável, `logcontext-protocol` Java puro
e `logcontext-spring-boot-starter` JAR comum (starter depende do protocolo, nunca do
monitor/JPA/H2). Incorporar origem FILES/STARTER, aplicações integradas, várias
instâncias e presença na seleção/dashboard. Presença conectada não significa incidente
criado ou dados analisados; mostrar gap/política sanitização quando relevante. Não
exigir arquivo para STARTER e não misturar saúde de integração com status de incidente.
Leia `docs/handoff/02b-starter-integration.md` e preserve guia simples
`/applications/connect`, snippets e CSRF.
Integrar cadastro, ingestão e contexto em dashboard de inspeção: seleção da aplicação,
filtros/paginação, detalhe sanitizado, status e Copiar Contexto para IA.
Concluir o MVP local sem SPA, IA automática ou nova infraestrutura externa.

CONTEXTO E PRÉ-CONDIÇÕES
Stack Java 21/Maven, monitor Boot 3.5.16 e suporte declarado starter Boot 3.5.x,
MVC/Thymeleaf/Tailwind 4 CLI, H2/JPA/Flyway, Security com CSRF, Docker multi-stage
não-root e roots logs read-only. Pacote do monitor `dev.logcontext.monitor`, protocolo
Java puro e starter sem dependência do monitor/JPA/H2; core puro e adaptadores externos.
Leia AGENTS.md, docs/architecture.md e docs/handoff/01-setup.md a 04-context.md;
inspecione classes/templates/testes reais, preserve versões e mudanças existentes.
M1: build/CSS/shell/security/DB; M2: aplicações/fontes/raízes/cadastro;
M3: ingestão FILES por parser Java e STARTER por eventos estruturados do protocolo
(sem JSON/texto reparsed), Incident/Occurrence/IncidentRepository, checkpoint FILES
por bytes/geração e STARTER por `applicationId+instanceId+sequence`; replay distinto
da fingerprint, cursor e gap explícitos. M2b fornece `BoundedStarterClient` validado,
mas não worker de polling. V3 é integração e V4 é ingestão; não editar migrations
aplicadas nem adivinhar a próxima numeração sem inspecioná-las.
M4: regras detalhadas compartilháveis no protocolo antes do buffer/HTTP starter e
defesa adicional no monitor; ContextSnapshot/ContextFormatter, ContextGenerationService
e GET /incidents/{id}/context text/plain/no-store. `conservative-v1` precede a ingestão
e permanece nos dados históricos, que não podem ser reconstruídos. A versão nominal
da política detalhada será a que M4 efetivamente definir.
Se predecessor material faltar, reporte bloqueio; não reimplemente pipeline para
fazer tela funcionar. Logs brutos nunca chegam à UI, DB, clipboard ou logs internos.

EXECUÇÃO MULTIAGENTE — RESPONSABILIDADES E ORDEM
1. monitor-orchestrator verifica M1–M4 e estabelece/cria IncidentQuery, assinaturas
   de serviços, forms/view models, paginação/contadores, rotas, nomes de views e
   contrato de fragmento/atributos DOM usados no polling/clipboard.
   ux-specialist faz uma rodada inicial somente leitura propondo organização,
   estados, foco, pausa/feedback e mobile; orquestrador consolida antes da implementação.
2. Rodada paralela (até 2 especialistas implementando):
   - spring-boot-specialist: consultas/projeções persistence, serviços de consulta/
     status, controllers/forms/mapeadores do dashboard, GET / redirect e testes
     H2/MockMvc atribuídos. Possui arquivos Java e eventual índice/migration cujo
     nome/ordem tenham sido aprovados pelo orquestrador; não altera templates/assets.
   - thymeleaf-specialist: templates incidents/fragments e assets JS de polling/
     clipboard/fallback, CSS específico e testes de apresentação atribuídos; segue
     view models/DOM acordados. Não altera backend, migrations ou package/lockfile.
   - monitor-orchestrator: contratos compartilhados, configuração/build se necessário,
     testes end-to-end/integrados e documentação; não duplica tarefas de implementação.
3. Integrar backend+templates e verificar filtros/status/CSRF; depois ux-specialist
   revisa somente leitura no browser quando disponível: teclado/mobile, foco/seleção,
   polling, clipboard negado e feedback. Não edita simultaneamente arquivos da UI.
   Correções voltam aos respectivos donos; orquestrador executa fluxo completo do
   MVP, CSS/build e smoke Docker, além de inspecionar fronteira de dados sanitizados.
4. Antes de delegar, fornecer contexto/contratos, requisitos, arquivos exatos,
   testes e retorno exigido (arquivos/símbolos/decisões/comandos/resultados/bloqueios).
   Um dono por arquivo; pom/dependências, configuração global, Docker/Compose,
   contratos e docs do orquestrador. Numerar migrations centralmente. Fixtures e
   testes backend/UI/integração têm donos distintos. Não modificar contrato sem
   alinhamento ou executar outro módulo em paralelo. Serializar builds/CSS/lockfile
   e testes com target/DB/porta compartilhados; paralelo só com recursos isolados.
5. Se especialista/browser não estiver disponível, documentar e assumir tarefa
   possível explicitamente, reportando a verificação bloqueada. Handoff registra
   delegação real, integração, revisão UX e critérios comprovados ou pendentes.
   A conclusão é responsabilidade do orquestrador após verificar os resultados.

REQUISITOS DE CONSULTA E ROTAS
1. GET / redireciona ao dashboard GET /incidents. Seleção é a aplicação estável,
   não uma instância. Sem app selecionada, pedir seleção e mostrar estado inicial;
   não misturar incidentes de várias aplicações implicitamente. Aplicações FILES podem
   ter fontes de arquivo; aplicações STARTER existem sem `LogSource`/arquivo, conforme
   modelo real de origens separadas. Respeitar enabled, limits e revisões dos serviços M2.
2. IncidentQuery suporta applicationId, severity/status opcionais, from/to UTC,
   paginação 25 default/100 máximo. Query string é estado compartilhável e validado.
   Ordenação estável lastSeen desc, UUID como tie-breaker; sem N+1/coleções completas.
3. GET /incidents/fragment entrega apenas fragmento de lista/contadores sanitizados;
   GET /incidents/{id} entrega detalhe. Incident deve pertencer à seleção quando
   applicationId fornecido. UUID/filtro inválido=400, inexistente/mismatch=404.
4. POST /incidents/{id}/status aceita OPEN/IN_PROGRESS/RESOLVED, CSRF, binding restrito
   e PRG. Validar app/id e concorrência com ingestão. Atualizar status nunca perde
   contagem/amostra; ocorrência posterior reabre resolvido conforme M3.
5. Projeções/view models, nunca entidades JPA ou ParsedLogEvent nos controllers.
   Reutilizar IncidentRepository/serviços; filtros na consulta DB, não memória.

INTERFACE E REGRAS DE NEGÓCIO
6. Seletor de aplicação e atalho ao cadastro. Exibir nome local validado/escapado,
   origem FILES/STARTER e enabled; mostrar saúde FILES separada da presença STARTER e
   ambas separadas do status dos incidentes. STARTER agrega presença por instância,
   usando identidade `applicationId+instanceId`; informar portas validadas/último contato
   somente conforme projeção segura existente. Sem LogSource não significa sem fonte
   para STARTER. Presença usa lease/heartbeat observado pelo monitor, não prova que
   polling/eventos/incidentes existem; M2b ainda não faz polling de ingestão. O M5
   exibe a lacuna/incidente quando esses dados já forem fornecidos pelos contratos M3;
   não implementar ou assumir a ingestão para a tela.
7. Lista mostra severidade textual/badge, causa raiz ou ausência, frame alvo ou
   ausência, firstSeen/lastSeen, count, status e indicação LOW_CONFIDENCE/truncado/
   sanitização. Não apresentar causa extraída como diagnóstico definitivo.
8. Filtros severidade/status/período e limpar filtros. Contadores respeitam aplicação
   e escopo documentado; separar total do filtro e total da página.
9. Detalhe: mensagem/stack sanitizados selecionáveis, primeiro/último exemplo,
   policy/version, flags, count e ação de status. Não incluir caminho host ou dump
   bruto. th:text em conteúdo de log, nunca th:utext; CSS não interpreta dados do log.
10. Estados: sem aplicações, sem fontes FILES, STARTER sem instâncias ou aguardando
    conexão, connected/offline conforme lease real, sem incidentes, sem resultados do
    filtro, estados FILES WAITING_FILE/UNREADABLE/PAUSED/BACKPRESSURE/LIMIT_REACHED,
     reconexão/erro seguro, lacuna STARTER e versão real de sanitização (`conservative-v1`
     histórica se ainda presente, versão detalhada definida por M4) ou truncamento. Gap/cursor deve
    ser apresentado como perda possível de buffer volátil, não falha da fingerprint nem
    garantia de entrega. Erros não mostram payload/stack interno; não chamar presença de
    “logs analisados” sem incidentes efetivamente ingeridos.
11. Polling JS mínimo 3s: uma requisição por vez, preserva query string/seleção,
    só atualiza lista/contadores, pausa em tab invisível e tem controle Pausar/Retomar.
    Não substituir detalhe, roubar foco/seleção de texto ou deslocar scroll.
    Pausar com seleção/foco interativo na região; falha mostra feedback seguro,
    retry com backoff limitado. Página funciona com refresh manual sem JS.
12. Copiar Contexto para IA: gesto do usuário chama endpoint existente, valida sucesso
    e usa navigator.clipboard.writeText. Só anunciar sucesso após Promise resolver.
    Clipboard indisponível/negado -> textarea readonly com Markdown selecionável,
    botão Selecionar e instrução de cópia manual. Falha HTTP não copia erro como contexto.
    Não regenerar prompt no browser, guardar em localStorage ou enviar a domínio externo.
13. HTML semântico, labels, erros associados, navegação teclado/foco, contraste,
    badges com texto, aria-live discreto em feedback. Não anunciar lista inteira a
    cada poll. Mobile-first; stack com scroll horizontal interno e texto selecionável.
14. Tailwind compilado no build local, classes completas; não adicionar CDN, HTMX,
    Bootstrap, SPA ou plugin de layout. Reutilizar fragments/build M1.
15. Paginação/consultas bounded; retenção/checkpoints e identidade replay continuam M3.
    Consulta/presença deve considerar origem FILES ou STARTER sem inventar entidade
    `LogSource` para integração. Nova migration apenas para índice justificado por
    consulta, após inspecionar versão atual, sem editar migrations aplicadas.
    Nenhuma ação exporta bruto, faz análise automática ou lê código-fonte.

CRITÉRIOS DE ACEITE
- Fluxo FILES: cadastrar app/fonte -> append log -> ver incidente -> recorrência
  aumenta count -> filtrar/inspecionar -> resolver -> nova ocorrência reabre -> copiar.
- Fluxo STARTER: iniciar integração e aparecer aplicação/instância/presença sem arquivo;
  integrar ingestão fornecida por M3, em que evento estruturado gera incidente;
  cursor/replay `applicationId+instanceId+sequence` não infla count, ocorrência nova com mesma
  fingerprint pode aumentar count, e lacuna do buffer volátil aparece explicitamente.
- Reiniciar conserva cadastro, incidente/status/checkpoint; instância após reboot tem
  identidade nova, lease/presença segue heartbeat fresco e replay não infla count.
- Contexto copiado é exatamente o Markdown sanitizado do endpoint M4, limitado,
  sem valores sensíveis das fixtures e sem diagnóstico inventado.
- Filtros/paginação isolam apps, estado sobrevive ao poll e links compartilham seleção.
- Mutações sem CSRF são negadas; XSS de log nunca executa; erros seguros.
- UI utilizável sem JS para consultas/status e por teclado/mobile; clipboard tem fallback.
- Docker continua reproduzível/offline em runtime e porta permanece loopback.

TESTES MÍNIMOS
- Repositório/H2: filtros combinados, período/UTC, ordem estável, paginação,
  isolamento de duas apps, projeções e contadores sem N+1 relevante.
- MockMvc: páginas/fragments/detalhe, UUID/filtro inválido, 404/mismatch, status com
  e sem CSRF, PRG e conflito concorrente seguro. XSS sintético escapado em render.
- Fluxo integração: arquivo temporário -> pipeline real -> H2 -> HTTP -> Markdown;
  duas ocorrências mesma fingerprint, replay, resolved/reopen e restart simulado.
- Browser se ferramenta disponível: seleção/filtros, pausa/poll sem foco perdido,
  clipboard sucesso/negado e fallback, falha HTTP, teclado e viewport mobile.
  Sem browser, informar lacuna e passos manuais; não afirmar acessibilidade auditada.
- Capturar DB/respostas/Markdown/logs internos: nenhum token/senha/CPF/e-mail/JDBC
  original das fixtures sintéticas. Não usar logs reais com dados pessoais nos testes.
- Rodar verify, build CSS e Docker Compose smoke final quando disponíveis; documentar
  comandos, resultados, skipped e bloqueios. Não repetir suites sem mudança relevante.

ENTREGA FINAL
Antes da entrega, aplique a skill domain-learning para uma revisão curta de
aprendizados comprovados, sem subagente adicional. O orquestrador é o único editor
de docs/domain-learnings.md: registre só conhecimento novo importante que evite
erro/decisão futura; não copie requisitos ou handoff. Concluir que não houve
aprendizado novo é um resultado válido e não exige editar a memória.
Durante o trabalho, consulte registros apenas em regra complexa ou erro recorrente.
No handoff, indique IDs adicionados/atualizados ou ausência de aprendizado novo.
Atualize README com fluxo de uso, screenshots apenas sintéticas se úteis, paths do
container, rotação suportada/limites, retenção/backup e revisão do contexto antes de
compartilhar. Atualize docs/architecture.md para refletir contratos reais.
Crie docs/handoff/05-dashboard.md com rotas/filtros, view models, JS/poll/clipboard,
migrations/índices, testes e critérios comprovados ou bloqueados. Inclua checklist
funcional final do MVP, sem prometer garantia universal de sanitização/entrega/IA.
Pare ao concluir o Módulo 5; não ampliar produto para integrações de IA ou outras linguagens.
```
