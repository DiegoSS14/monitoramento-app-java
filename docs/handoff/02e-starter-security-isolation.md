# Starter — isolamento de autenticação HTTP (30/11/2026)

## Mudança
`LogContextSecurityAutoConfiguration`, registrada em AutoConfiguration.imports, cria
`logContextSecurityFilterChain` com HIGHEST_PRECEDENCE apenas quando enabled=true,
Servlet/MVC, beans do starter e uma SecurityFilterChain do host já existem. Executa
depois da segurança padrão Boot para não suprimi-la por backoff. Dependências Security
web/config são opcionais: o starter não instala Spring Security no consumidor sem ela.

Matcher: exclusivamente GET `/log-context/v1/info` e `/log-context/v1/events`, igualdade
de URI sem contextPath; nenhuma liberação de prefixo ou wildcard. A decisão valida
exatamente um Authorization Bearer com a credencial do starter. Sessão/principal do host
não satisfazem o requisito. Ausente/inválido/duplicado =>401/no-store, sem redirect.
Filtro Servlet e controller continuam defesa adicional; decisão da cadeia não depende
de o OncePerRequestFilter executar uma segunda vez.

Cadeia stateless sem request-cache/login/basic/logout; CSRF permanece habilitado e
nenhuma cadeia ou configuração BFF do consumidor é editada. Host privado e mutações
continuam submetidos à cadeia/CSRF originais. Implementação/revisão/integração pelo
orquestrador; especialista fez revisão somente leitura de ordenação e isolamento.

## Provas e instalação
`LogContextSecurityAutoConfigurationTest` cobre token válido/ausente/inválido/duplicado,
usuário autenticado sem token, contextPath, caminhos semelhantes, POST fora do matcher,
host privado protegido e CSRF ativo. Confirma defaultSecurityFilterChain do Boot preservada,
starter desligado e ausência de Security sem quebrar startup.

`mvnw.cmd -B -ntp -pl logcontext-protocol,logcontext-spring-boot-starter -am install`:
BUILD SUCCESS, protocolo6/starter53 testes, 0 falhas/erros/skips, JAR instalado Maven local
na versão existente 0.2.0-SNAPSHOT. Não rodado reactor inteiro/monitor, Docker ou restart do
Saturno nesta atividade. Testes usam segurança sintética, não a BFF em execução.

## Atualização e limites
Parar Eventos, recarregar dependências Maven da IDE, `mvn clean package` na raiz do
Eventos e reiniciar completamente com perfil/token atuais. Monitor já contém as correções
de cursor anteriores; nenhuma reinstalação manual do starter necessária no mesmo Maven local.
Emitir erro após ready e consultar dashboard. Não apagar banco/checkpoints.

Uma cadeia do host com mesma prioridade máxima ou filtros Servlet globais externos ainda
pode interferir; não prometido bypass universal. Rota GET sem token deve continuar401.
Nenhum arquivo do Eventos foi alterado. Revisão domain-learning: nenhum registro novo;
ordenação/backoff e matching restrito estão documentados neste contrato.
