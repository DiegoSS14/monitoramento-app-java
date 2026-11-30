# Adaptação após o módulo 2 — Starter e cadastro automático

Copie o bloco inteiro para o chat que implementou o módulo 2. Este pedido altera
deliberadamente o escopo anterior: autoriza biblioteca instalada na aplicação alvo,
integração HTTP e build Maven multimódulo. Os planos 3–5 precisam ser revisados.

```text
Atue como monitor-orchestrator, arquiteto/engenheiro Java 21, Spring Boot, Logback,
Thymeleaf, Tailwind e Docker. Você já implementou o módulo 2 do Monitor de Logs &
Contexto para IA. Adapte o projeto existente à integração por starter descrita abaixo.
Responda em português. Autorizo delegação aos especialistas e a reorganização
multimódulo necessária. Execute a adaptação e as verificações, não apenas um plano.

MOTIVAÇÃO E OBJETIVO
O cadastro atual exige nome, pacote-base, raiz, caminho relativo, tipo de fonte e
posição inicial. Isso obriga o usuário a conhecer caminhos/configurar arquivos.
Queremos adicionar uma dependência Maven à aplicação Spring Boot alvo e fazê-la
aparecer automaticamente no monitor, sem arquivo .log obrigatório ou caminho manual.
Não procurar processos nem varrer portas. Porta é endereço, não identidade.

O starter é uma biblioteca JAR executada DENTRO da aplicação alvo, não outro serviço
que o usuário inicia. O monitor continua sendo a aplicação web executável. Manter
fontes de arquivo como alternativa avançada, sem apagar cadastros/histórico existentes.
Esta etapa entrega starter funcional, autorregistro, presença/instâncias e endpoints
limitados de eventos. Não implementar incidentes/fingerprint/dashboard final antes
dos módulos seguintes. Preparar e testar a leitura HTTP; não persistir payload de
eventos nesta etapa. Mostrar conexão e capacidades, não fingir ingestão de incidentes.

CONTEXTO REAL A RESPEITAR
Leia AGENTS.md, docs/architecture.md, docs/handoff/01-setup.md,
docs/handoff/02-applications.md e a skill domain-learning; consulte memória pertinente.
Inspecione código real. M1 tem Java 21, Boot 3.5.16, Maven wrapper, MVC/Thymeleaf,
Tailwind CLI root, H2/JPA/Flyway, CSRF e filtro Host/Origin local, Docker multi-stage.
Fonte CSS REAL: src/main/resources/static/css/input.css; script build:css gera app.css.
Preserve o acoplamento script/Docker COPY/exclusão Maven; não recrie paths do plano.

M2 implementou no pacote dev.logcontext.monitor:
- MonitoredApplication: UUID, name, basePackage, parserId, enabled, timestamps,
  version, configurationRevision, List<LogSource>.
- LogSource: UUID, applicationId, FILE/DIRECTORY, rootId, relativePath,
  initialPosition, state, configured e revision. Arquivar preserva UUID, não deleta.
- MonitoredApplicationRepository e LogSourceAccess, este somente valida paths/raízes.
- TargetApplicationUseCases/Service, ApplicationForm/ApplicationsController e views
  applications/list/form. Nome de variável Thymeleaf application é reservado;
  usar targetApp ou outro nome não reservado conforme implementação existente.
- V1 baseline; V2 monitored_application/log_source; version otimista, 20 aplicações,
  10 habilitadas, 10 fontes/app. Não editar migrations aplicadas ou apagar dados.
Núcleo do monitor continua sem Spring/JPA/HTTP/NIO. Nenhum evento bruto cruza
persistência/UI/export/logging interno. Não enviar dados a provedores de IA ou ler
código-fonte da aplicação alvo.

ESTRUTURA MAVEN E COMPATIBILIDADE
1. Reorganizar para POM pai packaging=pom com módulos:
   - monitor/: aplicação atual, JAR executável monitor.jar.
   - logcontext-protocol/: DTOs/protocolo versionado puros Java, sem Spring/JPA/HTTP.
   - logcontext-spring-boot-starter/: autoconfiguração, Logback/Log4j2, buffer e endpoints;
     JAR normal, sem repackage/main/servidor independente.
   Um terceiro módulo pequeno evita copiar contratos entre monitor e starter;
   justificar/documentar essa separação. Starter não depende do monitor, JPA ou H2.
2. Mover código/resources/testes preservando conteúdo e paths relativos internos,
   manter DB/volume/caminho do arquivo H2 e migrations existentes. root mantém wrapper,
   Docker/Compose e docs; scripts/lockfile CSS têm localização única explicitada.
   Se package/lockfile permanecer root, ajustar script para monitor/src/... e sources.
3. BOM/parent e plugins fixados, repackage só monitor. Starter autoconfigura via
   AutoConfiguration.imports e condições: enabled=true, servlet MVC e provider SLF4J suportado.
   Desabilitado por padrão; teste sem Logback/MVC não quebra startup. Primeiro suporte
   declarado: Java 21 + Boot 3.5.x + MVC/Logback; sem prometer Boot 4/WebFlux/outros.
4. Docker copia POMs de todos os módulos antes de go-offline, compila CSS e executa
   reactor verify; runtime copia somente monitor/target/monitor.jar. Sem skipTests,
   Node/Maven runtime ou novos serviços externos. Preserve usuário/volume/loopback.
5. mvn install instala protocolo/starter no Maven local para uso em outro projeto.
   README distingue desenvolvimento local e publicação futura: não afirmar que há
   artefato público. Não exigir instalar monitor para executar a aplicação alvo.

IDENTIDADE E CONFIGURAÇÃO DO STARTER
6. Propor e implementar namespace logcontext.* com exemplo:
   logcontext.enabled=true (somente perfil local)
   logcontext.monitor-url=http://127.0.0.1:8090
   logcontext.application-id=pedidos-api
   logcontext.base-package=com.exemplo.pedidos
   Credencial de integração via variável de ambiente; não copiar segredo real na UI.
   application-id estável/validado e separado do nome visível; spring.application.name
   fornece nome/default de ID quando válido, com orientação se faltar ou conflitar.
   instanceId UUID novo a cada boot; startup timestamp e porta real após WebServerInitializedEvent.
   Uma aplicação estável pode ter várias instâncias em portas distintas. Reboot gera
   instância nova, não substitui silenciosamente outra em execução.
7. basePackage explícito tem prioridade. Pode inferir só quando houver um único pacote
   de autoconfiguração inequívoco do Boot; em múltiplos/ausentes informar necessidade
   de configuração, sem escolher pacote de framework nem inspecionar código-fonte.
   Manter caminho manual claro; não prometer inferência universal.
8. Após servidor pronto, registro + heartbeat periódico com timeouts/backoff/jitter.
   Monitor indisponível não impede startup nem requisições da aplicação alvo.
   Registro idempotente por applicationId+instanceId; limite/rate limit e lease
   por instante de RECEBIMENTO no monitor. Ex.: heartbeat 10s, offline após 30s.
   enabled do monitor significa participação no acompanhamento, não autorização
   para ligar/desligar app alvo; heartbeat não reabilita app desativada pelo usuário.
   Não sobrescrever nome/basePackage editados nem revisões via heartbeat. Reportar
   conflito de configuração com segurança e permitir correção explícita.

PROTOCOLO HTTP LOCAL VERSIONADO
9. Definir DTOs imutáveis com limites, schemaVersion=1, sem tipos Logback/framework.
   Info: applicationId/instanceId/name/basePackage/bootTime/protocolVersion/capabilities.
   Registro: identidade e endereço anunciado; nunca credencial dentro do payload.
   Evento: sequence, occurredAt, severity, logger, mensagem e cadeia de exceções/frames
   estruturados sanitizados; flags/policyVersion. Não expor MDC arbitrário ou argumentos
   de logging/toString, environment, propriedades, URLs JDBC, paths host ou source code.
10. Starter oferece GET /log-context/v1/info e GET /log-context/v1/events
    ?after=<sequence>&limit=<n>. Sequência monotônica POR instância; evento identificado
    por applicationId+instanceId+sequence. Retorno tem eventos, oldest/latestAvailable,
    nextCursor e gap quando cursor pediu algo já sobrescrito. Cursor=último evento
    retornado, não último existente; paginação não salta eventos. Negar cursor/limit
    inválidos; reboot/cursor de outra instância tratado explicitamente.
11. Monitor recebe POST /integrations/v1/registrations e heartbeat autenticados.
    Define resposta de registro e eventual confirmação/probe de info com limites.
    Não criar endpoint público para cadastrar URL arbitrária sem autenticação.
    Health/presença não significam eventos já viraram incidentes. Nesta etapa validar
    cliente bounded de info/eventos e protocolo em testes, não iniciar pipeline M3.
12. HTTP DTOs bounded: body máx. 256KiB; lote padrão 25/máximo 100 e teto total
    de resposta 256KiB; buffer padrão até 1000 eventos E 8MiB (vale o primeiro teto).
    Evento máx. 32KiB, mensagem 8KiB, 32 causas/256 frames por causa. Ajustar limites
    coerentemente e documentar política de truncamento/lacuna; configurar máximos absolutos.
    GET com no-store e MIME JSON; sem URLs de payload ou logging de bodies/Authorization.

CAPTURA E SANITIZAÇÃO SEM PREJUDICAR A APLICAÇÃO
13. Appender Logback preserva appenders/níveis existentes, não faz chamada HTTP/DB
    em append(), não bloqueia esperando monitor e não acumula fila ilimitada.
    Começar WARN/ERROR; permitir níveis configuráveis, sem coletar todo DEBUG por padrão.
    Handoff documenta se logs muito cedo no boot não são capturados.
14. Transformar evento em snapshot limitado usando ThrowableProxy/frames; respeitar
    limites antes de alocar/copiar cadeias. Buffer nunca guarda referência ao evento
    Logback, Throwable, argumentArray ou objeto bruto. Raw só em processamento transitório.
    Nesta etapa usar supressão conservadora de TODO texto livre antes do buffer/HTTP:
    mensagem, logger/thread livres, stack textual/paths/MDC. Preservar IDs/severity,
    instantes e classes/métodos validados estruturalmente. Marcar conservative-v1.
    M4 acrescentará regras detalhadas compartilháveis; não implementar duas políticas
    divergentes nem liberar texto bruto para demonstrar integração funcionando.
15. Falha/truncamento da captura/sanitização tem marcador/contadores seguros; não
    propagar erro para aplicação nem usar payload original como fallback. Não fazer
    garantia absoluta de impacto zero: demonstrar limites/latência razoável em teste.
    Excluir logs da própria integração e proteger recursão; instalar appender uma vez,
    desconectar no shutdown, testar reinicialização/reconfiguração do contexto.
16. Eventos sobrescritos têm lacuna explícita; persistência futura distingue replay
    de nova ocorrência pelo ID do evento, não fingerprint. Definir bootstrap do
    consumidor futuro com escolha novas mensagens/histórico limitado disponível;
    não prometer histórico antes do starter iniciar nem durabilidade do buffer.

AUTENTICAÇÃO, ENDEREÇOS E DOCKER
17. Integração opt-in local. Token compartilhado de integração configurado nos dois
    lados via ambiente/config segura; autenticar cada registro/heartbeat/info/eventos,
    comparação segura e credencial jamais persistida em registros/UI/logs. HTTP puro
    apenas no contexto local suportado; não ampliar para acesso remoto neste escopo.
18. Não desativar CSRF global: no monitor, exceção só nas rotas exatas máquina-máquina,
    protegidas por token, sem autenticação de sessão como alternativa. Forms mantêm CSRF.
    Revisar filtro Host/Origin existente e testes, sem bypass amplo para integração.
    No starter, não substituir SecurityFilterChain do consumidor ou permitir todas
    suas rotas; proteger endpoints independentemente da chain do host. Se a segurança
    do host negar mesmo com token de integração, orientar exceção restrita nessas rotas
    de leitura; não exigir abrir os demais endpoints nem enfraquecer a aplicação.
19. Nesta versão validar URLs anunciadas e destino do cliente: HTTP, host explícito
    localhost/127.0.0.1, porta válida, path fixo, sem userinfo/fragments/redirects,
    timeout e body limit. Para Docker, usar allowlist explícita de host/porta de
    integração controlada pelo operador; não aceitar qualquer rede privada porque
    ela foi anunciada. Evitar SSRF por registro, DNS/redirect ou endpoint customizável.
20. Porta real é descoberta; endereço alcançável não pode ser inferido só dela.
    Configurar advertised-base-url para Docker/NAT quando necessário. Explicar:
    localhost no contêiner aponta para o próprio contêiner. Monitor Docker->host
    precisa endereço/porta permitidos, como host.docker.internal conforme plataforma;
    app host->monitor usa porta publicada loopback. Se bind do alvo não aceitar a
    conexão dessa topologia, mostrar problema de alcance, não afirmar descoberta plena.
    Não expor portas publicamente, montar socket Docker, varrer portas ou abrir redes
    por conveniência. Documentar caminho local simples primeiro e Docker explicitamente.

MODELO E PERSISTÊNCIA SEM QUEBRAR M2
21. Separar identidade estável da aplicação, instância/presença e origem de eventos.
    Não enfiar URL/porta em rootId/relativePath ou adicionar HTTP a SourceType mantendo
    FILE/DIRECTORY com campos obrigatórios incompatíveis. Criar contrato claro para
    fonte integrada/instância, preservando LogSource e cadastros de arquivos.
    Integrada pode existir sem LogSource de filesystem; serviço/M2 validation distingue
    modos FILES e STARTER. Mesmo applicationId não gera app duplicada em cada heartbeat.
22. Nova migration após última existente, nunca editar V1/V2. Adicionar identidade
    externa/origem/instâncias e índices/uniquidade; instante recebido/lease, protocolo,
    endpoint validado, configuração sem segredo. Migração conserva UUIDs/revisões/fontes
    arquivadas/versionamento. Após restart monitor, presença aguarda heartbeat fresco,
    sem considerar instâncias antigas conectadas só porque DB tinha lastSeen.
23. Autorregistro adiciona app sob limites existentes; definir comportamento de
    conflito application-id/basePackage. Manter várias instâncias da mesma aplicação
    com identidade de execução separada. Nenhuma chamada remota inicia/para processo.

FRONT-END SIMPLES — TEXTOS BREVES E EXATOS
24. Página Aplicações com CTA principal "Conectar aplicação". Duas opções:
    - "Conexão automática" — "Adicione a dependência à sua aplicação Spring Boot.
      Ela aparecerá aqui quando iniciar."
    - "Arquivo de log" — "Use esta opção para aplicações sem a integração."
    Arquivos permanecem acessíveis em modo avançado, não desaparecer sem migração.
25. Conexão automática mostra um guia de três passos:
    "1. Instale a biblioteca" (comando Maven local real e snippet dependency).
    "2. Configure sua aplicação" (snippet mínimo com URL/ID e referência a ambiente
    para token, nunca valor secreto; pacote-base como override explicado).
    "3. Inicie a aplicação" — "O monitor reconhece a aplicação quando ela inicia."
    Snippets usam coordenadas/versões/config implementadas, não fictícias. Botões
    "Copiar dependência"/"Copiar configuração" só anunciam sucesso após clipboard
    resolver; fallback seleção manual, sem copiar token de sessão para snippet.
26. Estados claros, sem jargões de protocolo:
    "Aguardando conexão" — "Inicie sua aplicação com a integração habilitada."
    "Conectada" — "A integração está disponível. A análise de incidentes será
    ativada na etapa de ingestão." (nesta fase, não dizer que logs são analisados).
    "Sem conexão" — "A aplicação parou ou não consegue alcançar o monitor."
    "Configuração necessária" — "Informe o pacote-base na configuração da integração."
    "Conexão não autorizada" — "Confira a credencial de integração nos dois lados."
    Exibir nome, instâncias/portas validadas e último contato; ocultar UUID/protocolo
    em detalhes técnicos. Endereço não é segredo, mas nunca refletir URL inválida.
27. Pacote-base ajuda: "Pacote onde fica sua classe principal, por exemplo
    com.exemplo.pedidos." Não exibir seletor com único formato; default Java/Spring.
    Na opção arquivos, defaults e configurações avançadas; explicar caminho relativo
    com exemplo curto coerente com raiz selecionada, sem confundir host/container.
    Quando faltarem raízes, instrução acionável no guia de configuração, não apenas
    "solicite ao operador" para uma ferramenta usada pelo próprio desenvolvedor.
28. Sem texto longo sobre engenharia/módulos em todo campo, sem prometer automação
    quando config faltar. HTML semântico, teclado, foco, erros associados, mobile,
    th:text para conteúdo externo e CSRF nas ações humanas. Não adicionar SPA/CDN.
    Poll de presença bounded (ex. 5s) opcional; página funciona com refresh sem JS.

EXECUÇÃO MULTIAGENTE
29. Orquestrador primeiro fixa estrutura/build, protocolo/modelo/rotas/segurança e
    arquivos permitidos. Criar contratos compartilhados compiláveis antes de delegar.
    Máximo dois especialistas implementando simultaneamente:
    - spring-boot-specialist: módulo starter, appender/buffer/autoconfig/endpoints/
      autorregistro e testes isolados; não altera protocolo ou POM pai unilateralmente.
    - thymeleaf-specialist: guia/lista/formulários/snippets/copiar/presença e testes
      UI atribuídos, seguindo view models definidos; não altera backend/starter.
    - orquestrador: reorganização Maven/Docker/CSS, protocolo/core compartilhado,
      receptor registro/heartbeat no monitor, model/schema/serviços/adaptador HTTP,
      wiring/segurança, testes integrados e documentação. Não duplicar trabalho delegado.
30. ux-specialist revisão inicial/final somente leitura, fora da rodada de edição,
    focada em onboarding curto e estados honestos. Um dono por arquivo; migrations
    numeradas centralmente. Serializar builds/outputs/DB/portas compartilhados.
    Especialistas retornam arquivos, decisões, comandos/resultados/bloqueios e
    candidatos de aprendizado com evidência; só orquestrador edita memória.
    Não usar modelos/agentes indisponíveis como se tivessem executado tarefas.

CRITÉRIOS DE ACEITE E TESTES OBRIGATÓRIOS
- Reactor verify funciona; monitor executável e starter JAR comum; mvn install
  permite projeto consumidor separado resolver starter/protocolo no Maven local.
- Aplicação de teste/fixture com starter disabled não expõe endpoints/captura nem
  tenta registrar; enabled captura WARN/ERROR e mantém logging existente.
- Duas apps/instâncias em portas distintas aparecem corretamente, heartbeat não
  duplica, restart muda instanceId; conflitos/limites/configuração inválida seguros.
- Inicializar alvo com monitor desligado funciona; retry posterior registra;
  desconexão/lease/restart monitor atualizam presença corretamente.
- Teste buffer/overflow/byte count/truncamento/gaps/paginação/cursores/concorrência;
  sem dependência de sleeps longos ou microbenchmark frágil. appender não chama rede.
- Token/senha/CPF/e-mail/JDBC sintéticos nunca aparecem em buffer/JSON/DB/UI/logs
  internos; falha de sanitizer fecha fronteira, sem fallback ao original.
- Auth deny/allow em todos endpoints; CSRF dos forms preservado, Host/Origin,
  redirects/destinos não permitidos/body oversized e SSRF rejeitados.
- Migração V1/V2+nova em H2 arquivo conserva cadastro e fontes; ausência de eventos
  brutos no schema e ausência de tokens persistidos. Regressão dos testes M1/M2.
- HTTP real em porta aleatória/fixture separada prova registro->info->eventos e
  duas instâncias; mocks sozinhos não comprovam a integração entre artefatos.
- UI renderizada com escaping/erros/estados, snippets válidos, teclado/mobile e
  clipboard denied fallback. Reportar browser indisponível sem alegar verificação.
- Build CSS e jar continuam coerentes; docker compose config/build/smoke quando
  daemon disponível. Sem Docker, relatar quais aceites não foram comprovados.
- Não afirmar suporte universal de Boot/logging, sanitização absoluta ou custo zero.

DOCUMENTAÇÃO E PRÓXIMOS MÓDULOS
31. Atualizar AGENTS.md e arquitetura: substituir limite projeto único/sem agentes
    remotos pela decisão explícita de starter opt-in local, preservando proibição
    de envio à IA/coleta de código. Atualizar README com instalação local, guia
    mínimo, auth, perfis, topologia Docker, buffer/perdas e suporte declarado.
32. Revisar os prompts 03/04/05: M3 consome FILES ou eventos estruturados do starter,
    sem converter JSON de volta em texto para reparsing; cursor/checkpoint por
    instância e replay key próprios, política de lacunas, fingerprint comum.
    M4 define sanitização detalhada compartilhável antes do buffer/HTTP no starter
    e defesa adicional no monitor; núcleo compartilhado sem dependências do app
    monitor. M5 integra origem/instâncias/presença no dashboard mantendo UX simples.
    Não executar esses módulos nesta adaptação; atualizar contratos/aceites dos planos.
33. Criar docs/handoff/02b-starter-integration.md com estrutura/assinaturas/protocolo,
    migrations, versões, instalação/exemplo real, matriz de segurança/topologia,
    comandos/resultados, limitações e o que fica para M3–M5. Revisar aprendizados
    via skill domain-learning sem agente adicional; registrar apenas novos fatos
    importantes comprovados ou indicar ausência, sem transformar plano em evidência.
34. Finalizar com resumo dos arquivos, fluxo de uso e aceites comprovados/bloqueados.
    Não apagar trabalho M1/M2, não inventar teste/build/Docker executado, não ampliar
    para integração IA, Docker socket, SSE, WebFlux ou descoberta por varredura de portas.
```
