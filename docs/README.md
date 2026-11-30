# Planejamento do MVP

Esta sessão adapta as instruções do workspace e define contratos; não implementa
código da aplicação. Use os prompts em ordem, um por chat, no mesmo workspace.

## Documentos
- [Auditoria de agentes e skills](workspace-audit.md)
- [Arquitetura, contratos e especificação Docker](architecture.md)
- [Memória curada de aprendizados](domain-learnings.md) — consulta seletiva, não contrato.

## Prompts completos de execução
1. [Setup + Docker + estrutura web](modules/01-setup.md)
2. [Cadastro/seleção de aplicações e fontes](modules/02-applications.md)
3. [Leitor/watch + parser Java + fingerprint](modules/03-ingestion.md)
4. [Sanitizador + contexto Markdown](modules/04-context.md)
5. [Dashboard, filtros e ações](modules/05-dashboard.md)

### Adaptação proposta após M2
[Starter Spring Boot e cadastro automático](modules/02b-starter-integration.md):
prompt para o chat que implementou M2 adaptar os artefatos existentes, criar biblioteca
de integração local e simplificar a interface. O pedido autoriza explicitamente
mudança para Maven multimódulo e integração na aplicação alvo. A solução ainda
precisa ser executada/validada; ao implementá-la, revisar os contratos e planos 3–5
antes de continuar a sequência original.

Copie o bloco inteiro do módulo para um novo chat. Cada prompt contém contexto,
dependências, contratos esperados, regras, critérios de aceite, testes e entrega.
Os blocos já autorizam explicitamente a execução multiagente do módulo selecionado,
sob coordenação de `monitor-orchestrator`; não é necessário acrescentar autorização.
O agente deve inspecionar a implementação anterior e produzir seu handoff em
`docs/handoff/`; esses arquivos só existirão após a execução dos módulos.

## Estratégia multiagente
Use `monitor-orchestrator` como agente principal ao iniciar cada chat. Ele fixa
contratos e arquivos permitidos antes da delegação, integra resultados e verifica
os critérios finais. Os módulos continuam sequenciais, um por chat.

| Módulo | Trabalho paralelo após definição dos contratos | Revisão/integrador |
| --- | --- | --- |
| 1 | `spring-boot-specialist`: backend/DB/security; `thymeleaf-specialist`: shell/CSS | Orquestrador: build/Docker e integração; `ux-specialist`: revisão da UI |
| 2 | `spring-boot-specialist`: cadastro/acesso seguro/persistência; `thymeleaf-specialist`: formulários | Orquestrador: contratos/integração; `ux-specialist`: revisão do fluxo |
| 3 | Duas instâncias de `spring-boot-specialist`: parser/fingerprint e filesystem | Orquestrador: sanitizador conservador, transações/checkpoints, integração |
| 4 | Duas instâncias de `spring-boot-specialist`: sanitizador e formatter Markdown | Orquestrador: snapshot, endpoint, wiring e testes integrados |
| 5 | `spring-boot-specialist`: consultas/status; `thymeleaf-specialist`: dashboard/poll/clipboard | `ux-specialist`: revisão inicial/final; orquestrador: integração e aceite do MVP |

Cada prompt define a sequência, ownership dos arquivos, testes e retorno exigido.
Até dois especialistas implementam em paralelo; revisão UX ocorre em rodada própria,
somente leitura. Contratos compartilhados e build/configuração global ficam com
o orquestrador. Migrations têm um único dono e numeração coordenada.
Builds e testes com diretório de saída, DB ou porta compartilhados são serializados.
Se um especialista estiver indisponível, o orquestrador registra e assume sua tarefa;
resultados e limitações devem constar do handoff.

**Dependência de segurança:** o módulo 3 já usa supressão conservadora antes de
persistir. O módulo 4 aumenta a utilidade do texto sanitizado, mantendo a fronteira.

## Memória entre chats
A skill `domain-learning` orienta o próprio orquestrador, sem agente adicional.
Consulte `docs/domain-learnings.md` por assunto quando houver regra específica
complexa ou erro recorrente. No encerramento de módulo/atividade relevante, faça
uma revisão curta e registre somente aprendizado novo importante com evidência,
contexto e ação preventiva. Sem novidade relevante, o arquivo não é alterado.
Até 15 registros ativos; consolidar/remover superados em vez de acumular histórico.
Especialistas propõem candidatos; somente o orquestrador edita a memória.

**Estado documentado:** M1 possui [handoff](handoff/01-setup.md), com validação local
reportada e verificações de contêiner pendentes; consultar handoffs e arquivos reais
para determinar o estado dos demais módulos, não inferir execução a partir dos planos.
Reinicie o OpenCode para carregar os agentes e skills adaptados nesta sessão.
