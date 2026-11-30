# Refinamento do fluxo pós-M5

## Escopo entregue
Implementação direta pelo orquestrador, sem delegação. Monitoramento reúne seleção,
lista e inspeção; duas colunas desktop, uma mobile. Não muda ingestão, núcleo,
persistência, protocolo, migrations ou dependências. Configuração/pausa continuam
em páginas próprias com atalhos contextuais: não foi criada SPA nem editor modal.

## Arquivos e contratos
- Controllers `IncidentDashboardController`, `ApplicationsController` e
  `IntegratedApplicationsController`: `incidentId` opcional em GET lista/fragmento;
  app obrigatória para inspeção completa, validação UUID e ownership existentes.
  Status com `workspace=true` retorna via PRG à lista/app/incidente/filtros e âncora.
  Cadastro/edição bem-sucedidos retornam ao monitoramento da aplicação.
- Templates `incidents/{list,fragment,detail}.html`: inspeção compartilhada via
  `inspection` e `sampleEvidence(sample)`; última amostra principal, primeira
  expansível; cópia/visualização/status no topo, fingerprint/metadados recolhidos.
  Filtros de período e resumo de origem recolhidos; gap/desabilitação têm avisos.
- Templates `applications/{list,form,integrated-form,connect}.html` e header:
  Ver incidentes abre app diretamente; editor avisa sobre pausa estrutural antes
  do envio; header conserva seleção nos modelos que a fornecem; adicionar reúne
  instruções starter e entrada FILES. Salvar não pausa/retoma implicitamente.
- `static/js/incidents.js`: troca explícita de app faz GET sem filtros anteriores;
  foco na inspeção pela âncora; polling preserva seleção mas não troca o detalhe.
  Clipboard segue endpoint M4, same-origin, fallback e validação de sucesso.
- CSS compilado `static/css/app.css`; input/build/lockfile preservados.
- `MonitorSecurityConfiguration`: Referrer-Policy `same-origin`, sem referência
  externa; filtro Origin e CSRF inalterados. Chromium antes emitia Origin nula no
  POST sob no-referrer; depois emitiu origem correta, sem exceção ao filtro.
- Testes alterados: `ApplicationsControllerTest`, `IncidentDashboardControllerTest`,
  `IncidentContextControllerTest`, `ModuleOneWebAndPersistenceTest`,
  `ApplicationsTemplateStructureTest`, `IncidentsTemplateStructureTest`.
  Cobrem PRG contextual, 400/404, render integrado/independente, sanitização,
  CSRF e rejeição de Origin nula. README e arquitetura atualizados.

## Verificações reais
- `npm.cmd run build:css` e `node --check monitor/src/main/resources/static/js/incidents.js`: passaram.
- Final `powershell.exe -NoProfile -NonInteractive -Command '& .\mvnw.cmd -B -ntp verify'`:
  BUILD SUCCESS, protocolo 6 testes, starter 33, monitor 131; zero falhas/erros,
  seis skips de filesystem por condições Windows. JAR final empacotado.
- Primeira suite focada: 32 testes, duas falhas de expectativa (page/size default
  no redirect e alias entry no template), corrigidas antes do verify completo.
- Wrapper bash `./mvnw` falhou ao mover Maven por permissão; wrapper Windows passou.
- Duas verificações intermediárias rodaram testes com sucesso mas repackage falhou
  porque o smoke segurava o JAR no Windows. Encerrado somente processo do smoke;
  package sem testes passou para retomada, e verify final com testes passou depois.
- Playwright em JAR/DB temporários isolados, porta 18081: cadastro FILES com leitura
  histórica explicitamente confirmada -> redirect selecionado -> incidente real;
  Inspecionar mantém lista e move foco; copiar confirmou sucesso; negação simulada
  mostrou textarea/seleção, preservadas durante polling; HTTP 500 simulado não copiou
  erro nem abriu fallback; status resolveu e manteve inspeção; edição de nome retornou
  ao mesmo alvo. Sem JS, link Markdown disponível e status salvo IN_PROGRESS.
- Viewport 390x844: documento 375px, painel 335px, sem overflow horizontal global.
  Não é auditoria WCAG nem verificação de todos os navegadores. Smoke realizado antes
  dos últimos avisos de gap/desabilitação, cobertos pela renderização/testes finais.
- Browser comprovou POST Origin null/403 antes da política e origem correta/cadastro
  aceito depois. Serviço temporário encerrado ao finalizar; banco real não usado.
- Docker não executado nesta atividade; configuração/imagens não foram alteradas.

## Limites e próximos cuidados
Navegação de inspeção é GET da página inteira com estado na URL, não troca AJAX.
Editar preserva aplicação, mas não restaura todos os filtros/inspeção anteriores.
Polling só atualiza lista; presença e detalhe são snapshots explicitamente estáticos.
Habilitar/pausar ainda exige área Configuração. Guia de conexão não detecta chegada
automaticamente; botão Abrir monitoramento é explícito. STARTER não foi exercitado
em browser nesta rodada; suites existentes de integração passaram.
Fixture sintética gerou incidente sem classe/frame estruturais reconhecidos: ausência
foi exibida honestamente; parser/fingerprint não alterados neste refinamento.
Revisão de aprendizado: registrado DL-004 com evidência real do navegador.
