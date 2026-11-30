# Handoff M2c — captura opcional Log4j2 no starter

## Plano executado

1. Separar lifecycle de captura do tipo específico de backend e manter protocolo/buffer/sanitização comuns.
2. Selecionar somente o provider SLF4J efetivamente ativo: Logback existente ou Log4j2.
3. Fazer captura Log4j2 por appender root, com filtro, severidade, budget, estrutura de causas/suppressed e sanitização conservadora antes do buffer.
4. Manter `log4j-core` opcional no starter para não impô-lo a consumidores Logback; validar com eventos sintéticos.

## Implementação

- `LogContextCapture` abstrai lifecycle de instalação/remoção; `LogContextLifecycle` guarda interface e pede seleção ao `LogContextCaptureInstaller`.
- `LogContextCaptureInstaller` identifica provider atual por classe concreta `ILoggerFactory`: `ch.qos.logback.classic.LoggerContext` ou `org.apache.logging.slf4j.Log4jLoggerFactory`. Provider desconhecido falha fechado na inicialização do starter (marca configuração required) sem quebrar o alvo.
- `LogbackCaptureInstaller` isola linkage opcional Logback; adapter existente mantém comportamento.
- `Log4j2Capture` é appender Log4j2, usa `ConservativeEventSanitizer` comum, `EventBuffer` comum e exclui logs internos. Captura texto transitório somente para sanitizar; causas/suppressed estruturalmente, sem persistir texto de stack/arquivo/número de linha. Budget de bytes, no máximo 32 causas e 256 frames/causa; `TRUNCATED` marcado. FATAL mapeia para ERROR; WARN é threshold padrão.
- `log4j-core` fica dependency optional do starter; `log4j-slf4j2-impl` é escopo test apenas, pois o starter não deve substituir o backend SLF4J do alvo. Saturno tem ambos no classpath conforme `mvn dependency:tree` inspecionado nesta sessão; consumidor ainda precisa atualizar o artefato instalado no Maven local.
- Autoconfiguração requer Servlet/MVC e SLF4J API, não Logback fixo. Ainda não cobre WebFlux ou backend proprietário/sem provider SLF4J conhecido.

## Testes e verificações

- Testes adapter: sanitização de credenciais/PII/JDBC sintéticos antes do buffer; severidades e WARN default; cadeia principal e suppressed; remoção de arquivo/linha/stack text; budget/truncamento; instalação/remoção em contexto Log4j2 isolado.
- Seleção de provider testada para Logback, factory Log4j2 e provider desconhecido.
- Comando focado: `mvnw -B -ntp -pl logcontext-spring-boot-starter -am -Dtest=Log4j2CaptureTest,LogContextCaptureInstallerTest,LogContextAppenderTest,LogContextAutoConfigurationTest,LogContextLifecycleTest -Dsurefire.failIfNoSpecifiedTests=false test` — BUILD SUCCESS, 6 testes protocolo + 25 starter, sem falhas/erros.
- Suite completa de testes dos módulos protocolo/starter: `mvnw -B -ntp -pl logcontext-spring-boot-starter -am test` — BUILD SUCCESS, 6 protocolo + 43 starter, 0 falhas/erros. O classpath de teste contém ambos providers e avisa múltiplos bindings; isso é apenas teste. Captura Log4j2 executa em contexto isolado; seleção também validada pelo factory class name. Produção Saturno tem provider Log4j2 ativo segundo árvore Maven, mas o artefato M2c requer `mvn install` e reinício/build do consumidor para prova final.
- Não executado reactor completo `verify`, consumidor externo após instalação ou smoke no Saturno. Sem migration/schema/monitor/protocolo alterados.
- Nenhum aprendizado novo comprovado para `docs/domain-learnings.md`.
