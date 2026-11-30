# Monitor de Logs & Contexto para IA

Ferramenta web local para reunir informações de aplicações Java/Spring Boot e
facilitar o diagnóstico de problemas. O objetivo do produto é organizar erros,
agrupar incidentes e preparar contexto sanitizado para análise humana com IA.
**Nenhum dado é enviado automaticamente a provedores de IA**, e a ferramenta não
coleta código-fonte.

## O que está disponível hoje

- Conexão automática de aplicações Spring Boot MVC/Servlet por uma biblioteca **starter**,
  com captura de logging para Logback ou Log4j2 quando esse backend está ativo via SLF4J.
- Cadastro, edição, seleção e habilitação/desabilitação de aplicações.
- Exibição de instâncias conectadas e último contato com o monitor.
- Captura de WARN/ERROR no alvo e disponibilização de eventos sanitizados em um
  buffer temporário, por endpoints autenticados.
- Cadastro por arquivo ou diretório de logs como alternativa avançada.
- Ingestão contínua de fontes FILES e de eventos estruturados STARTER, com deduplicação
  por fingerprint e replay separado, persistência de incidentes/checkpoints em H2.
- Dashboard local de incidentes por aplicação, filtros, inspeção sanitizada, atualização
  automática pausável, atualização de status e geração/cópia manual de contexto Markdown.

Uma aplicação aparecer como **Conectada** significa que o monitor observou heartbeat
recente; isso não prova por si só a existência de eventos ou incidentes. Revise o estado
da fonte e os avisos de lacuna/política no dashboard. O contexto é produzido somente sob
ação explícita, não é enviado automaticamente a provedores e deve ser revisado antes de
compartilhar. A sanitização é defensiva e heurística, não garantia universal de remoção.

## Como o projeto está organizado

### Fluxo de uso integrado

1. Abra **Monitoramento** e escolha a aplicação. Com JavaScript, a troca abre a
   consulta imediatamente e limpa filtros do alvo anterior; sem JS, use Aplicar filtros.
2. Clique em **Inspecionar**: a lista permanece junto da evidência sanitizada,
   em duas colunas no desktop e uma no celular. A seleção fica na URL.
3. **Copiar contexto para IA**, visualizar Markdown e salvar o estado estão no topo
   da inspeção. A última amostra é principal; a primeira pode ser expandida.
4. Abra **Mais filtros** para período UTC ou **Configuração e conexão** para fontes,
   instâncias e atalhos de edição/pausa. Esse resumo não é atualizado pelo polling.
5. **Adicionar aplicação** reúne instruções do starter e entrada para cadastro de
   arquivo. Salvar cadastro/edição retorna ao monitoramento daquela aplicação.

Configuração continua uma página própria para administração e habilitação/pausa;
os botões **Ver incidentes** abrem diretamente a aplicação, sem seleção repetida.
Nenhuma pausa ou retomada ocorre implicitamente ao editar. A página independente
do incidente continua disponível em `/incidents/{id}`.

| Diretório | Responsabilidade |
| --- | --- |
| `monitor/` | Aplicação web executável que você inicia |
| `logcontext-spring-boot-starter/` | Biblioteca executada **dentro da aplicação alvo** |
| `logcontext-protocol/` | Contratos Java compartilhados pelo monitor e pelo starter |
| `examples/target-fixture/` | Aplicação de exemplo para experimentar a integração |
| `docs/` | Arquitetura, contratos e registros das entregas |

Você inicia apenas o monitor e sua própria aplicação. As duas bibliotecas não são
serviços adicionais. No projeto alvo, basta declarar a dependência do starter;
o Maven resolve o protocolo automaticamente.

O starter seleciona o provider SLF4J ativo e suporta captura por **Logback** ou
**Log4j2**. `log4j-core` é dependência opcional do starter; ele não substitui o backend
do alvo. O suporte requer Spring MVC/Servlet e provider SLF4J Logback ou
`log4j-slf4j2-impl`; outros backends não são presumidos. Um provider não suportado não
deve impedir o startup do alvo, mas não terá eventos capturados. Consulte
`docs/handoff/02c-log4j2-capture.md` para limites e verificações.

Com Spring Security já configurado no alvo, o starter reserva somente GET
`/log-context/v1/info` e `/log-context/v1/events` em uma cadeia própria protegida pelo
token de integração, sem exigir login corporativo. As demais rotas e o CSRF do alvo
permanecem protegidos pela configuração original. Não é necessário liberar caminhos
manualmente para a integração Spring Security padrão; filtros globais externos ou
cadeias com prioridade máxima conflitante exigem avaliação. Veja
[isolamento de segurança](docs/handoff/02e-starter-security-isolation.md).

Após atualizar o starter SNAPSHOT, recarregue as dependências Maven do alvo e reinicie-o
completamente. Reinicie também o monitor atualizado: o consumo contínuo depende da
correção de cursor/instância no monitor, não apenas do novo JAR no alvo. Não é necessário
apagar banco ou checkpoints. Captura Log4j2 acompanha recarga de configuração e usa o
classloader da aplicação. Evidências e limites: [correções STARTER](docs/handoff/02d-starter-ingestion-fixes.md).

---

## Passo a passo: executar localmente

Este é o caminho mais simples para começar, com monitor e alvo no mesmo computador.

### 1. Prepare o ambiente

Requisitos:

- **JDK 21**.
- **Node.js e npm** para gerar o CSS durante o build — não são necessários em runtime.
- Aplicação alvo com **Spring Boot 3.5.x, Spring MVC e Logback**.

O projeto usa Spring Boot **3.5.16** e inclui Maven Wrapper; não é necessário
instalar Maven separadamente. Execute os comandos abaixo na **raiz deste projeto**.
O suporte inicial não inclui Boot 4, WebFlux ou outros backends de logging.

### 2. Compile a ferramenta e instale as bibliotecas

Windows / PowerShell:

```powershell
npm.cmd ci
npm.cmd run build:css
.\mvnw.cmd install
```

Linux / macOS:

```sh
npm ci
npm run build:css
./mvnw install
```

O comando `install` executa os testes, gera o monitor e instala as bibliotecas no
repositório Maven local. **Os artefatos ainda não estão publicados em um repositório
público.** Em outro computador, será necessário instalá-los também.

Se quiser instalar somente as bibliotecas para um consumidor, sem construir o monitor:

```powershell
.\mvnw.cmd -pl logcontext-protocol,logcontext-spring-boot-starter -am install
```

No Linux/macOS, use `./mvnw` no lugar de `.\mvnw.cmd`.

### 3. Configure a credencial e inicie o monitor

Escolha uma credencial aleatória de **32 a 512 caracteres**. Use a mesma credencial
no monitor e na aplicação alvo, mas não a coloque no código, no POM ou em arquivos
versionados. O exemplo abaixo solicita o valor sem incluí-lo no comando de inicialização.

PowerShell:

```powershell
$env:MONITOR_PORT = "8090"
$credencial = Read-Host "Credencial de integração" -AsSecureString
$env:MONITOR_INTEGRATION_TOKEN = [System.Net.NetworkCredential]::new("", $credencial).Password
java -jar monitor/target/monitor.jar
```

Bash (Linux/macOS):

```sh
export MONITOR_PORT=8090
read -rs -p 'Credencial de integração: ' MONITOR_INTEGRATION_TOKEN
echo
export MONITOR_INTEGRATION_TOKEN
java -jar monitor/target/monitor.jar
```

Abra **<http://127.0.0.1:8090/applications>** e clique em **Conectar aplicação**.
O guia também está em `/applications/connect`.

> A porta padrão é 8080; neste guia usamos 8090 para evitar conflito com o alvo.
> Execute o JAR da raiz para manter o banco padrão em `./data/monitor`. Para mudar
> essa localização, configure `MONITOR_DATA_DIR` com um diretório absoluto.

### 4. Adicione o starter à aplicação alvo

No `pom.xml` da sua aplicação Spring Boot, adicione:

```xml
<dependency>
    <groupId>dev.logcontext</groupId>
    <artifactId>logcontext-spring-boot-starter</artifactId>
    <version>0.2.0-SNAPSHOT</version>
</dependency>
```

Não adicione dependência do módulo `monitor`. O starter roda dentro do processo
da sua aplicação e não exige configurar um arquivo `.log`.

### 5. Configure o perfil local do alvo

No `application-local.properties` da aplicação alvo:

```properties
spring.application.name=pedidos-api

logcontext.enabled=true
logcontext.monitor-url=http://127.0.0.1:8090
logcontext.application-id=pedidos-api
logcontext.base-package=com.exemplo.pedidos
logcontext.integration-token=${LOGCONTEXT_INTEGRATION_TOKEN}
```

Substitua:

- **`application-id`** por um identificador estável da aplicação. Não use sua porta
  como identidade. Instâncias da mesma aplicação compartilham esse ID.
- **`base-package`** pelo pacote onde fica sua classe principal, por exemplo
  `com.exemplo.pedidos`.
- **`monitor-url`** pelo endereço em que você iniciou o monitor.

O nome visível vem de `spring.application.name`. Se `application-id` não for
informado, esse nome será usado quando for um ID válido. O pacote-base pode ser
inferido somente quando o Boot informa um único pacote inequívoco; configurá-lo
explicitamente evita ambiguidades.

**A integração é desabilitada por padrão.** Mantenha `enabled=true` apenas no perfil
local, não habilite a integração indiscriminadamente em produção.

### 6. Inicie a aplicação alvo

Em outro terminal, defina `LOGCONTEXT_INTEGRATION_TOKEN` com a **mesma credencial**
configurada no monitor e inicie o alvo com o perfil `local`.

Se você usa um JAR Spring Boot:

```sh
java -jar caminho/da-sua-aplicacao.jar --spring.profiles.active=local
```

Se usa uma IDE, configure a variável de ambiente e o perfil na configuração de execução.
Escolha uma porta diferente da usada pelo monitor, por exemplo 8081.

### 7. Confira a conexão na interface

Abra **Incidentes** no menu principal. Escolha a aplicação estável no seletor (não uma
instância); a aplicação aparece com origem STARTER, estado de presença e instâncias/último
contato. O dashboard pode mostrar nenhum incidente até que o poll M3 obtenha eventos.
Presença não é sinônimo de análise.

| Estado | Significado |
| --- | --- |
| Conectada | O monitor recebeu presença recente da integração |
| Sem conexão | O contato expirou; o alvo pode ter parado ou perdido acesso ao monitor |
| Configuração necessária | Há configuração pendente, como o pacote-base |
| Desabilitada | O acompanhamento foi desabilitado no monitor |

O starter tenta se registrar após o servidor estar pronto e envia heartbeat a cada
**10 segundos**. A presença expira após **30 segundos** sem contato. Monitor
indisponível não deve impedir o startup do alvo; a integração tenta novamente.

Você pode selecionar, editar ou habilitar/desabilitar o acompanhamento na interface.
**Desabilitar no monitor não encerra nem desliga a aplicação alvo.** Cada reinício
do alvo gera uma nova identidade de instância.

---

## Executar o monitor pelo VS Code

Para executar **monitor e exemplo na mesma janela**, abra o arquivo
`monitor-local.code-workspace` com **File → Open Workspace from File**. Ele inclui
explicitamente os quatro projetos Maven (o exemplo continua fora do reactor).
Aguarde `target-fixture` aparecer em **Java Projects** e selecione **Monitor + exemplo**
em Executar e Depurar. As duas execuções carregam o `.env` da raiz; o alvo ativa o
perfil `local`. Encerre execuções anteriores nas portas 8090/8081 antes de iniciar.
Se aparecer `The project 'target-fixture' is not a valid java project`, confirme que
esse workspace está aberto e execute **Java: Clean Java Language Server Workspace**
para reimportar. A configuração de launch não importa sozinha um projeto ausente.

1. Abra a **pasta raiz do projeto**, não somente `monitor/`.
2. Tenha o **Extension Pack for Java** instalado e o JDK 21 selecionado.
3. Aguarde a importação dos módulos Maven na seção **Java Projects**.
4. Em **Executar e Depurar**, selecione **Monitor — executar localmente** e pressione
   **F5** (ou **Ctrl+F5** para iniciar sem depuração).
5. Acesse <http://127.0.0.1:8090/applications>.

A configuração em `.vscode/launch.json` aponta para `MonitorApplication` no módulo
`monitor` e mantém o banco no `data/` da raiz. Para conectar alvos, disponibilize
`MONITOR_INTEGRATION_TOKEN` no ambiente herdado pelo VS Code, sem gravar o segredo
no `launch.json`. Se mudar o ambiente depois de abrir o editor, reinicie-o.

A execução usa o classpath Maven automático (`$Auto`), sem depender de JARs copiados
em `target/dependency` que podem desaparecer após um `clean`. Não há tarefa Maven
automática antes do debug. A preparação em `.vscode/tasks.json` é opcional e manual.

Se o VS Code ainda mostrar o projeto antigo, execute **Java: Clean Java Language
Server Workspace** na paleta de comandos e aceite a reinicialização/importação.
Somente `MonitorApplication` inicia o monitor; os módulos protocolo/starter não
têm aplicação principal. Não mantenha o JAR e a execução pela IDE na mesma porta.

Se a importação Java da IDE continuar com problemas, é possível depurar o JAR:
execute a tarefa **Monitor: iniciar JAR aguardando debugger (5005)** e depois escolha
**Monitor — conectar debugger ao JAR (5005)** em Executar e Depurar. O processo
aguarda a conexão antes de iniciar; breakpoints no código do monitor podem ser usados.
O JAR deve estar compilado e corresponder ao código atual. Encerre a tarefa ao terminar.

## Experimentar com a aplicação de exemplo

Depois de instalar as bibliotecas, compile o consumidor independente:

```powershell
.\mvnw.cmd -f examples/target-fixture/pom.xml verify
```

Defina `LOGCONTEXT_INTEGRATION_TOKEN` no terminal do exemplo e execute:

```sh
java -jar examples/target-fixture/target/target-fixture-0.1.0-SNAPSHOT.jar --spring.profiles.active=local
```

O exemplo usa **8081**, procura o monitor em **8090** e aparece como `pedidos-api`.
No VS Code aberto na raiz, também é possível selecionar **Exemplo pedidos-api —
executar localmente** em Executar e Depurar. Essa configuração ativa o perfil `local`
e carrega o `.env` da raiz. O exemplo usa `LOGCONTEXT_INTEGRATION_TOKEN` quando definido
e, na ausência dele, `MONITOR_INTEGRATION_TOKEN`. Se ambos estiverem definidos, os
valores devem coincidir. O botão Debug automático da classe não garante esse perfil
nem a leitura do `.env`; use a configuração nomeada para esse teste.
O endereço <http://127.0.0.1:8081/sample-warning> emite um aviso sintético para
experimentar a captura; após a ingestão pelo monitor, consulte o dashboard de incidentes.

## Alternativa avançada: cadastrar arquivos de log

1. Configure uma raiz permitida no monitor. Em execução local, por exemplo:

   ```properties
   monitor.allowed-roots[0].id=app-a
   monitor.allowed-roots[0].path=/diretorio/absoluto/existente/de/logs
   ```

   Use o caminho absoluto real do seu sistema. Essa configuração pode ser fornecida
   por arquivo externo ou pelas variáveis `MONITOR_ALLOWED_ROOTS_0_ID` e
   `MONITOR_ALLOWED_ROOTS_0_PATH`.
2. Na página Aplicações, escolha **Arquivo de log (avançado)**.
3. Informe nome e pacote-base; selecione o ID da raiz.
4. Informe somente o caminho **relativo**: `service.log` ou `subpasta/service.log`.
5. Escolha arquivo `.log` ou diretório e salve.

Fontes ausentes podem aparecer como **Aguardando arquivo**. Caminhos absolutos,
traversal (`..`), symlinks e tipos inválidos são rejeitados. A posição padrão é
**Do fim**; **Do início** requer confirmação de leitura histórica futura.

> A leitura ocorre somente enquanto a aplicação está habilitada. Cadastros existentes
> permanecem no banco; fontes removidas da configuração são arquivadas, não apagadas.

## Inspecionar incidentes e copiar contexto

1. Abra **Incidentes** ou `/incidents`, selecione uma aplicação e aplique os filtros de
   severidade, estado e período UTC. A seleção/filtros/página ficam na query string; use
   atualização manual se JavaScript estiver desabilitado. A lista é limitada a 25 por
   página (máximo 100).
2. Diferencie a saúde/configuração FILES e a presença/lease STARTER do status dos
   incidentes. `READY` em FILES representa configuração validada, não prova que houve
   leitura. STARTER pode existir sem arquivo `.log`; suas instâncias têm IDs novos após
   cada reinício do alvo. Lacunas sinalizadas podem corresponder a perda de buffer volátil
   ou avanço de cursor e não garantem nem negam entrega universal.
3. Abra um incidente para revisar causa/frame estruturais, amostras sanitizadas, flags e
   versão da política (histórico `conservative-v1` pode não conter texto). Causa extraída
   é evidência, não diagnóstico confirmado. Mudanças de status usam formulário CSRF e
   rejeitam snapshots obsoletos quando houve nova ocorrência.
4. Clique **Copiar contexto Markdown**. O browser pede ao endpoint M4 o texto limitado,
   exibe sucesso somente após `navigator.clipboard.writeText` resolver e oferece textarea
   selecionável quando o clipboard não está disponível. Em falha HTTP, nenhum erro é
   copiado. Revise o Markdown, inclusive avisos de sanitização/truncamento, antes de
   compartilhar manualmente com uma IA.

Polling atualiza somente lista/contadores a cada 3 segundos, pausa em aba oculta ou
quando foco/seleção está na lista e pode ser pausado/retomado. Não substitui detalhe,
filtros nem desloca deliberadamente o scroll.

## Executar o monitor com Docker Compose

Requer Docker Engine e Compose. Node/Java/Maven não são necessários no host para
construir o monitor em Docker; instalar o starter para um alvo desenvolvido no host
continua sendo um passo separado.

1. Copie `.env.example` para `.env`.
2. Defina `MONITOR_PORT`, a credencial `MONITOR_INTEGRATION_TOKEN` e os diretórios
   `LOGS_APP_A_HOST`/`LOGS_APP_B_HOST` existentes e legíveis. No Windows use `/`,
   por exemplo `D:/logs/app-a`.
3. Execute `docker compose up --build -d`.
4. Acesse `http://127.0.0.1:<MONITOR_PORT>/applications` — porta padrão 8080.
5. Pare com `docker compose down`; não use `down -v` se quiser preservar os dados.

O Compose atual inclui duas raízes de arquivos. Se for usar **somente starter**,
remova os dois bind mounts de logs e as quatro variáveis `MONITOR_ALLOWED_ROOTS_*`
do Compose. Não é necessário criar arquivos `.log` para a conexão automática.

O banco fica no volume `monitor-data`, em `/data/monitor`. A porta é publicada apenas
em loopback. O runtime é não-root; mounts de logs são somente leitura e o monitor lê
somente sob raízes permitidas, por caminhos relativos no contêiner, por exemplo
`/logs/app-a/service.log`. O Compose
não cria diretórios host ausentes.

### Endereços entre host e containers

**`localhost` sempre aponta para o ambiente do processo que o utiliza.** Dentro
de um container, ele não aponta para o host ou para outro container.

- `logcontext.monitor-url`: endereço do monitor alcançável pelo alvo, **sem path**.
- `logcontext.advertised-base-url`: endereço do alvo alcançável pelo monitor, com
  o path fixo **`/log-context/v1`**. A porta local descoberta não resolve NAT sozinha.
- `logcontext.allowed-monitor-targets`: lista explícita de pares `host:porta` para
  hosts não loopback usados pelo starter.
- `MONITOR_INTEGRATION_ALLOWED_TARGETS`: pares `host:porta` que o monitor pode consultar.
- `MONITOR_INTEGRATION_ALLOWED_INBOUND_HOSTS`: Host headers permitidos somente nos
  POSTs autenticados de registro/heartbeat, sem Origin; não libera as páginas humanas.

Exemplo **monitor Docker → alvo no host na porta 8081**:

```properties
# Na aplicação alvo, quando esta topologia for alcançável:
logcontext.advertised-base-url=http://host.docker.internal:8081/log-context/v1
logcontext.allowed-monitor-targets=host.docker.internal:8081
```

No monitor, configure `MONITOR_INTEGRATION_ALLOWED_TARGETS=host.docker.internal:8081`.
O alvo ainda precisa aceitar conexões vindas do container; um bind exclusivamente
loopback pode impedir isso. A disponibilidade de `host.docker.internal` depende
da plataforma. Não exponha portas publicamente para contornar problemas de alcance.

## Segurança e limites importantes

- Integração local opt-in, com Bearer token nos endpoints máquina-máquina.
- Forms mantêm CSRF. O starter não substitui a SecurityFilterChain do alvo; se ela
  bloquear a integração, permita somente os GETs `/log-context/v1/info` e
  `/log-context/v1/events`, mantendo a proteção por token do starter.
- Texto de eventos novos é sanitizado detalhadamente (`detailed-v1`) antes do buffer/HTTP;
  itens de buffer/histórico M3 `conservative-v1` permanecem suprimidos e não são reconstruídos.
  Não há MDC arbitrário, argumentos de logging ou caminhos host no snapshot.
- Buffer em memória: até **1000 eventos e 8 MiB**, valendo o primeiro teto.
  Evento: até **32 KiB**; resposta HTTP: até **256 KiB**.
- Captura começa após o alvo estar pronto; logs iniciais podem não ser capturados.
  Sobrescrita gera lacuna explícita; reiniciar o alvo perde o buffer.
- Não há varredura de processos/portas, Docker socket, coleta de código ou envio à IA.

## Banco, backup e desenvolvimento

Pare o monitor antes de copiar o banco H2. Localmente, preserve o diretório `data/`;
em Docker, faça backup do volume `monitor-data`. Não copie `.mv.db` aberto nem apague
migrations aplicadas. O token não faz parte dos registros persistidos.

O monitor lê arquivos por polling limitado e acompanha gerações após truncamento/rotação
detectáveis (incluindo tamanho menor que o offset); renomeações/recriações são tratadas
com nova identidade/geração. Um truncamento e crescimento acima do offset entre polls pode
ser indetectável em alguns providers. Não há garantia universal de entrega exatamente uma
vez. A retenção padrão é de 30 dias ou 10.000 incidentes, em lotes; checkpoints/cursor são
preservados para evitar recontagem após poda. A limpeza do arquivo H2 pode exigir manutenção
separada. Ao restaurar backup, use versão compatível e confira migrations antes de iniciar.

Para verificar o projeto:

```powershell
.\mvnw.cmd verify
```

Após alterar templates/JS/classes Tailwind, execute `npm.cmd run build:css`.
A fonte real é `monitor/src/main/resources/static/css/input.css`; a saída é `app.css`
no mesmo diretório. `package.json` e lockfile ficam na raiz; não há CDN em runtime.

## Solução de problemas

| Problema | O que verificar |
| --- | --- |
| Starter não é encontrado pelo Maven | Execute a instalação local e confira a versão `0.2.0-SNAPSHOT` |
| Aplicação não aparece | Perfil `local`, `enabled=true`, ID/pacote válidos, mesma credencial e URL do monitor |
| Sem conexão | Alvo em execução, alcance de rede, porta e allowlists; atualize a página |
| HTTP 401 | Credencial ausente, inválida ou diferente entre os dois lados |
| Configuração necessária/conflito | Configure o pacote-base e confira se o ID está sendo reutilizado por outra aplicação |
| Docker não inicia | Daemon ativo e diretórios dos bind mounts existentes; remova mounts se usar só starter |
| Fonte não legível | Permissões de leitura/travessia; no Docker, acesso para UID/GID 10001 |
| Porta ocupada | Altere `MONITOR_PORT` e ajuste `logcontext.monitor-url` |
| Banco não abre | Diretório gravável e nenhum outro processo usando o mesmo arquivo H2 |
| Build não consegue substituir o JAR no Windows | Encerre o monitor antes de recompilar o executável |

Para detalhes técnicos e limitações verificadas, consulte
[a arquitetura](docs/architecture.md) e
[o handoff da integração starter](docs/handoff/02b-starter-integration.md).
