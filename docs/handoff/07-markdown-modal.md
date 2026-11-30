# Visualização assíncrona do Markdown

## Escopo e arquivos
Alteração direta, sem delegação, restrita à apresentação. Nenhuma alteração em
backend, ingestão, persistência, migrations, dependências ou configuração de segurança.

- `templates/incidents/detail.html`: link progressivamente aprimorado, `dialog` com
  textarea readonly, botão Copiar texto e ícone X com nome acessível Fechar modal.
  Ícone SVG tem dimensões explícitas 24x24 e botão 44x44 com borda/fundo contrastantes.
  Não há botão Selecionar no modal; fallback anterior da cópia direta foi preservado.
- `static/js/incidents.js`: fetch same-origin/no-store, exige sucesso e text/plain,
  rejeita redirects, não interpreta HTML. Cópia integral do conteúdo carregado;
  confirmação apenas após Promise resolvida. Se clipboard falhar, seleciona texto
  automaticamente e orienta Ctrl+C/⌘C. Fecha por X, Escape ou clique fora, sem fechar
  por clique interno ou arraste iniciado dentro. Cancela leitura e descarta resposta
  tardia ao fechar; limpa conteúdo, restaura scroll/foco. Tab/Shift+Tab contidos.
  Polling aguarda modal fechar antes de substituir resultados.
- `static/css/input.css` e `app.css`: cursor-pointer global em button, role=button
  e inputs button/submit/reset; controles desabilitados usam not-allowed.
- `IncidentsTemplateStructureTest`: contratos de modal, ícone, controles, leitura
  segura, cancelamento e fechamento externo. Arquitetura atualizada.

## Verificações executadas
- `npm.cmd run build:css`: passou após últimas alterações.
- `node --check monitor/src/main/resources/static/js/incidents.js`: passou.
- `mvnw.cmd -B -ntp -pl monitor -am test -Dtest=IncidentsTemplateStructureTest,IncidentContextControllerTest,IncidentDashboardControllerTest -Dsurefire.failIfNoSpecifiedTests=false`:
  15 testes, zero falhas/erros/skips. Após ajuste final do X/backdrop, suite estrutural
  executada novamente: 3 testes, zero falhas/erros/skips.
- Playwright com template/assets reais em servidor temporário e endpoint/clipboard
  simulados: abertura sem navegação, texto exato e script sintético inerte, cópia
  integral em um clique, clipboard negado com seleção automática, HTTP 500/MIME
  inválido não exibidos como contexto, fechamento durante carga sem resposta tardia.
- Browser encontrou Shift+Tab escapando para body; adicionado ciclo explícito de foco
  e retestado Tab/Shift+Tab com sucesso. Mobile 390x844: modal 358x622.
- Última rodada confirmou ícone 24x24 com stroke escuro/fundo claro, clique interno
  mantém modal, clique fora fecha/restaura foco, X e Escape fecham. Cursor computado
  pointer nos botões da fixture. Não foi auditada cada página individualmente.

## Limites e handoff
Teste browser usou fixture extraída do template, não servidor Spring completo;
fronteira HTTP existente foi coberta pelo teste MVC/H2. Sem verify completo, novo
JAR ou Docker nesta atividade; reconstruir/reiniciar a execução para carregar os
assets novos e recarregar navegador. Serviço temporário encerrado após a verificação.
Sem JS ou suporte a dialog, link continua abrindo texto diretamente.
Revisão domain-learning: nenhum aprendizado novo relevante além destes contratos;
memória curada não alterada. Não houve auditoria WCAG ou de todos os navegadores.
