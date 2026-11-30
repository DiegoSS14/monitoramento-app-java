# Aplicações inativas e fechamento da inspeção

## Entrega
Implementação direta, sem subagentes. Escopo de apresentação e feedback dos controllers,
sem alteração de ingestão, persistência, migrations ou dependências.

- `applications/list.html`: cartões FILES e STARTER usam `application-inactive`
  exclusivamente quando enabled=false; indicação Inativa · monitoramento pausado,
  explicação de histórico preservado e flash de confirmação. Controles continuam ativos.
- `incidents/list.html`: seletor identifica Inativa; resumo recebe o mesmo estilo.
- `static/css/input.css`/`app.css`: fundo acinzentado, borda tracejada, sem sombra,
  título atenuado; sem opacity global para preservar legibilidade e ações.
- `ApplicationsController` e `IntegratedApplicationsController`: flash
  applicationStateMessage após sucesso; rotas/serviços/CSRF/versionamento preservados.
- `incidents/detail.html`: inspeção integrada fecha com ícone X 24x24 em link 44x44,
  alinhado à direita, aria-label/title Fechar inspeção; preserva aplicação/filtros.
  Página independente conserva link textual Voltar aos incidentes.
- Testes: `ApplicationsControllerTest`, `IntegrationBoundaryTest`,
  `ApplicationsTemplateStructureTest`, `IncidentsTemplateStructureTest`.

## Verificação
- `npm.cmd run build:css`: passou.
- `mvnw.cmd -B -ntp -pl monitor -am test -Dtest=ApplicationsControllerTest,IntegrationBoundaryTest,ApplicationsTemplateStructureTest,IncidentsTemplateStructureTest,IncidentContextControllerTest,StarterPollingRegressionTest -Dsurefire.failIfNoSpecifiedTests=false`:
  execução final BUILD SUCCESS, 19 testes, zero falhas/erros/skips.
- MVC/H2 reais comprovaram desabilitar/habilitar persistidos, classe de aparência
  apenas no cartão inativo e retirada na reativação, para FILES e STARTER. Heartbeat
  não reabilita integração desativada. Regressão de polling ignora alvos desabilitados.
- Primeira execução teve dois erros nos testes novos por usar XPath XML em HTML5;
  substituída inspeção por matcher da tag article identificada por UUID. Execução
  final passou; não foi constatada falha da mutação de estado no fluxo testado.
- Não executados nesta rodada: browser, verify completo, empacotamento JAR ou Docker.
  O ícone e navegação foram cobertos estruturalmente e o detalhe independente renderizado
  pela suite MVC existente; isso não representa auditoria visual/acessibilidade completa.

## Handoff
Reconstruir/reiniciar a execução para carregar código/assets novos. Desabilitar pausa
monitoramento, não encerra o processo alvo nem apaga histórico. Offline não equivale
a desabilitado. Resumo de presença continua snapshot até recarregar a página.
Revisão domain-learning: sem candidato novo relevante; memória não alterada.
