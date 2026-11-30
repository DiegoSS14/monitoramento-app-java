# Correções STARTER/Log4j2 — 30/11/2026

## Entrega e divisão
- Especialista ingestão: `StarterInfoClient`, `BoundedStarterClient`,
  `LogIngestionScheduler`, `IngestionCoordinator` e regressões HTTP/poll/gap.
- Especialista captura: lifecycle/installer/handle e `Log4j2Capture`, testes de
  recarga, classloader, remoção, não aditivos e processo Log4j2 real.
- Especialista integração: `StarterIngestionEndToEndTest`, HTTP sintético com snapshots
  sanitizados → coordinator real → UoW Spring transacional → H2 arquivo → MVC/Markdown.
- Orquestrador: contratos, revisão/integração, execução serial Maven/install e docs.
  Nenhum arquivo do Saturno, credencial, migration, protocolo wire ou frontend alterado.

## Contratos corrigidos
- `StarterInfoClient.events(endpoint, UUID instanceId, long after, int limit)` sempre
  envia identidade do boot. Overload antigo permite somente bootstrap zero, descobrindo
  identidade via info. Lotes são validados integralmente antes de escrita: app/instância,
  quantidade, ordem crescente, limites disponíveis e nextCursor. Scheduler compara app
  esperado, ignora desabilitadas/desconectadas e isola falha por instância.
- Gaps internos declarados permitem avançar somente até a sequência anterior ao evento
  disponível validado. Eventos após salto recebem SOURCE_GAP. Replay não incrementa;
  resposta inconsistente é rejeitada antes de escrita. Avanço de gap e commit seguinte
  continuam transações separadas; o commit mantém incidente/ocorrência/checkpoint juntos.
- Lifecycle passa o classloader do ApplicationContext. Adapter Log4j2 resolve contexto
  explicitamente, reinstala em troca de Configuration e usa guarda de identidade porque
  `updateLoggers()` também publica PROPERTY_CONFIG. Fecha removendo listener/attachments.
  Captura root e LoggerConfig não aditivos sem duplicação; preserva níveis/appenders.
  Colisão de nome falha fechada; ErrorHandler nunca reproduz payload/exceção no StatusLogger.

## Evidências executadas
- `Log4j2ProviderProcessTest` passou com Logback e log4j-to-slf4j ausentes no fork:
  provider Log4j2 real, classloader separado e captura antes/depois de reconfiguração.
- `StarterCursorHttpTest`, `StarterPollingRegressionTest`, `StarterGapRegressionTest`:
  cursor posterior, isolamento de falha, resposta inconsistente e gap H2 sem recontagem.
- E2E protocolo: erro sem Throwable, erro com causas/frames estruturais, páginas posteriores,
  poll vazio, replay, resolver/reabrir, formulário stale, dashboard, Markdown e ausência
  de segredos sintéticos nas respostas, dump lógico H2 e saída capturada. Não é uma única
  execução Saturno/Undertow/Devtools/BFF; captura Log4j2 é comprovada pelo fork separado.
- Primeiro build encontrou lambda inválida no teste fingerprint; corrigida. E2E inicialmente
  esperava extração de applicationFrame que o mapper STARTER atual não faz; ajustado para
  conferir causa/frames preservados e ausência explícita. Redirect atualizado ao workspace
  real com page/size. Nenhum desses ajustes removeu requisito de captura/recorrência.
- `mvnw.cmd -B -ntp install`: BUILD SUCCESS, **6 protocolo + 50 starter + 137 monitor**,
  zero falhas/erros, 6 skips symlink Windows. Percorre verify e instalou parent/protocolo/
  starter/monitor no Maven local, versão preservada `0.2.0-SNAPSHOT`.
- Executável reconstruído: `monitor/target/monitor.jar`. Não rodado Docker ou Saturno;
  nenhuma alegação de validação da biblioteca BFF real. Nenhuma mudança CSS a compilar.

## Como usar e limitações
1. Reiniciar monitor com executável/classes atuais (a correção de cursor fica no monitor).
2. Recarregar Maven do Saturno para resolver o SNAPSHOT local instalado, recompilar e
   reiniciar completamente. Não adicionar Logback se o projeto já usa Log4j2.
3. Emitir WARN/ERROR sintético após ready e consultar incidentes sem filtros restritivos.
   Não precisa apagar H2/checkpoints ou trocar ID de aplicação para usar a correção.

Presença continua heartbeat, não saúde de ingestão. UI de diagnóstico por instância e
adaptação da segurança BFF não foram implementadas: nenhuma autenticação global foi
afrouxada. Alterações programáticas de LoggerConfig sem evento de reconfiguração não
são reconciliadas automaticamente. Devtools completo do Saturno ainda não validado.
Buffer continua volátil e sanitização heurística. Campo applicationFrame STARTER permanece
ausente no mapper atual, embora causas e frames estruturais sejam preservados.

Revisão de memória: adicionado DL-005 (guarda contra reentrada no listener Log4j2).
