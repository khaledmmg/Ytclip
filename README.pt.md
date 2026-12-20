<div align="center">

# YtClip

**Baixe, corte e guarde vídeos e áudio — rápido, limpo e totalmente seu.**
Um baixador de Android premium baseado em yt-dlp · FFmpeg · aria2c

[English](README.md) · [العربية](README.ar.md) · [中文](README.zh.md) · [हिन्दी](README.hi.md) · [Español](README.es.md) · [Français](README.fr.md) · [বাংলা](README.bn.md) · **Português** · [Русский](README.ru.md) · [اردو](README.ur.md)

</div>

> **Aviso legal.** O YtClip é uma ferramenta de uso geral. Baixe apenas conteúdo que você possui ou que tem permissão
> para baixar, e respeite os termos de serviço dos sites que usa e a legislação do seu país.
> Veja [Aviso legal](#legal-pt).

---

### Por que o YtClip
O YtClip une o poder do **yt-dlp** a uma interface projetada como um aplicativo moderno de iOS/Material:
uma lista completa de formatos com tamanhos precisos, um cortador exato, medidor de velocidade ao vivo, gerenciamento
de fila e um navegador integrado — tudo em um único APK, sem anúncios e sem necessidade de conta.

### Destaques
| | |
|---|---|
| **Navegar e baixar** | Navegador integrado (YouTube, Facebook, Instagram, TikTok, X) com um botão **Baixar** de um toque, bloqueio de anúncios e rastreadores, e detecção de links da área de transferência, Compartilhar e "Abrir com". Adicione seus próprios sites, navegue no **modo anônimo** (sem cookies, sem histórico, sem pesquisas salvas) e **capture todos os links de vídeo** de uma página. |
| **Lista de qualidades inteligente** | Todas as qualidades reais de 144p até **4K**, além de **M4A / MP3 128K / MP3 320K**, cada uma com uma estimativa de tamanho honesta (o tamanho do arquivo que será realmente baixado). A lista completa aparece em poucos segundos. |
| **Corte preciso** | Dois modos: um **controle deslizante** de intervalo com ajustes de ±1 s / ±10 s e predefinições, ou **digitar** horas:minutos:segundos. Os tamanhos são atualizados ao vivo para o clipe, e o painel mostra *"Clip 0:45 of 3:10:40 · about 34 MB"*. |
| **Predefinições e memória por site** | Salve sua qualidade, legendas e extras favoritos como uma **predefinição** e aplique-a com um toque. O YtClip também lembra as últimas opções que você usou em cada site e as pré-seleciona. |
| **Capa e miniaturas** | A miniatura é sempre incorporada como capa (sem arquivos de imagem soltos). Título, capítulos e metadados também são incorporados. Miniaturas são exibidas para os downloads na fila e para os arquivos salvos. |
| **Legendas e tradução** | Opcional: original, inglês, árabe, francês, espanhol ou qualquer código de idioma — incluindo as legendas traduzidas automaticamente pelo YouTube. Incorpore no vídeo ou salve como `.srt`. Ou baixe apenas as legendas. |
| **Downloads turbo** | aria2c com até 16 conexões por arquivo, fila paralela (1–3 ao mesmo tempo), limite de velocidade, retorno automático seguro e **nova tentativa automática** quando a conexão cai. |
| **Medidor de velocidade ao vivo** | Velocidade total, pico e média com um gráfico ao vivo na aba Downloads, velocidade e tempo restante por arquivo, e velocidade na notificação. |
| **Uma fila que sobrevive** | Pause / retome / cancele cada download, *Pausar tudo*, *Cancelar tudo*, download em segundo plano com notificação persistente, retomada a partir de arquivos parciais. A fila é salva no dispositivo e volta se o Android fechar o aplicativo. Pressione e segure um download para **executá-lo em seguida**; **tente novamente** ou **limpe** os downloads com falha; veja o que falta e quanto tempo vai levar. |
| **Começar agora** | Um download que está aguardando a janela de agendamento, o Wi-Fi ou uma rede sem limite de dados pode ser iniciado imediatamente com um toque. |
| **Playlists e lotes** | Escolha vídeos de uma playlist, cole vários links de uma vez, compartilhe vários links com o YtClip ou importe links de um arquivo de texto. Modo opcional de um toque (sem painel). |
| **SponsorBlock** | Recorte opcionalmente os segmentos de patrocínio, introduções e encerramentos. |
| **Biblioteca** | Pesquise, filtre (vídeo / áudio / legendas), ordene, renomeie, compartilhe, exclua; miniaturas, rótulos `720P \| duração` e selos **CC**; totais de armazenamento. Toque em um arquivo para reproduzi-lo, pressione e segure para selecionar vários arquivos e abra os **detalhes** para ver o tipo, o tamanho, a duração, a resolução, a taxa de bits e a data. |
| **Reprodutor integrado** | Reproduz um arquivo baixado dentro do aplicativo: reproduzir / pausar, barra de progresso, velocidade (0,5× a 2×), tela cheia e compartilhamento. |
| **Dê um nome e nunca baixe duas vezes** | Digite o nome do arquivo no painel de download; o painel avisa quando o vídeo já foi baixado. |
| **Estatísticas e exportação** | Estatísticas de download (hoje, últimos 7 dias, vídeo / áudio, tamanho da biblioteca) e o histórico de downloads como arquivo CSV. |
| **Busca nas configurações e idioma** | Pesquise nas configurações e escolha o idioma do aplicativo: o do sistema ou um dos dez idiomas mais falados (inglês, chinês, híndi, espanhol, árabe, francês, bengali, português, russo e urdu). |
| **Temas** | 4 fundos + **Automático** (segue o sistema) × 10 cores de destaque vivas, animações sutis (podem ser desativadas). |
| **Dez idiomas e RTL** | Toda a interface é traduzida para os dez idiomas mais falados e é exibida da direita para a esquerda quando seu celular usa árabe ou urdu. |
| **Conta do Google** | Entre no aplicativo (ou importe `cookies.txt`) para vídeos com restrição de idade e verificações de robô. Os cookies são armazenados apenas no seu dispositivo. |
| **Toques profissionais** | Aviso de pouco armazenamento, atalhos do inicializador (*Colar e baixar*, *Colar e baixar áudio*, *Downloads*), relatório de falha no próximo início, registro completo de erros dos downloads com falha, registro de alterações dentro do aplicativo. |

### Instalação

**A partir de uma versão publicada (mais fácil)**

1. Abra a página **Releases** do repositório e baixe o `app-release.apk` mais recente junto com `sha256sums.txt`.
2. Verifique o download (recomendado): `sha256sum -c sha256sums.txt`.
3. Instale o APK: permita "fontes desconhecidas" e escolha *Instalar mesmo assim* se o Play Protect avisar sobre o desenvolvedor.

O YtClip precisa do **Android 10 (API 29) ou mais recente** em um dispositivo **arm64-v8a**.

**Compilar na nuvem (sem Android Studio)**

1. Faça um fork deste repositório no GitHub (ou envie-o para o seu próprio repositório).
2. Abra **Actions → CI → Run workflow**. O fluxo de trabalho executa os testes de unidade e o Android lint, compila o APK de versão reduzido, verifica-o e grava sua soma de verificação SHA-256.
3. Com *publish* ativado, é criada uma **Release** do GitHub com a tag `v<versão>` com o APK assinado, a soma de verificação e o relatório de verificação. Com *publish* desativado, baixe o APK nos **Artifacts** da execução (`ytclip-release-apk`).
4. O fluxo de trabalho **CI** é executado em cada push e pull request e mantém um APK de depuração (`ytclip-debug-apk`) por 7 dias.

**Compilar no seu computador**

```bash
git clone <repository-url>
cd YtClip
tools/ci.sh                     # every check CI runs, a debug APK and the shrunk release APK
tools/ci.sh --release           # the same, and a signed release APK in build/dist/
```

Requisitos: JDK 17 e o SDK do Android (compile SDK 36 com build-tools). O Gradle 9.9.3 vem do wrapper (Android Gradle Plugin 9.5.3, Kotlin 2.5.0), e seu download é verificado com a soma de verificação SHA-256 oficial. `tools/ci.sh` também precisa do Rust (com o alvo `aarch64-linux-android`), do cargo-ndk e de um NDK: ele compila o motor em Rust para os testes e para o APK.

*Assinatura.* O Android se recusa a instalar um pacote não assinado, portanto o APK de versão é sempre assinado. Sem uma chave própria, ele é assinado com a chave de desenvolvimento pública em `keystore/ytclip-dev.p12`: qualquer pessoa que possa ler o repositório pode compilar um APK que o Android aceitaria como atualização do YtClip. Para uma versão real, crie sua própria chave (`keytool -genkeypair -v -keystore ytclip-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias ytclip`), mantenha-a privada e defina estas variáveis de ambiente antes de `tools/ci.sh --release` ou adicione os segredos correspondentes do repositório ao fluxo de trabalho **CI**:

| Variável de ambiente | Segredo do GitHub | Significado |
|---|---|---|
| `YTCLIP_KEYSTORE_FILE` | `YTCLIP_KEYSTORE_BASE64` (base64 do keystore) | arquivo keystore |
| `YTCLIP_KEYSTORE_PASSWORD` | `YTCLIP_KEYSTORE_PASSWORD` | senha do keystore |
| `YTCLIP_KEY_ALIAS` | `YTCLIP_KEY_ALIAS` | alias da chave |
| `YTCLIP_KEY_PASSWORD` | `YTCLIP_KEY_PASSWORD` | senha da chave |

Um APK assinado com sua própria chave não pode atualizar um assinado com a chave de desenvolvimento: desinstale o YtClip uma vez antes de trocar.

*Emulador / x86_64.* O APK contém apenas bibliotecas nativas `arm64-v8a`. Para um emulador x86_64, compile as duas ABIs:

```bash
YTCLIP_ABIS=arm64-v8a,x86_64 tools/ci.sh
```

### Fluxos de trabalho

| Fluxo de trabalho | Quando | O que faz |
|---|---|---|
| **CI** (`.github/workflows/ci.yml`), job `verify` | push e pull request em `main`, ou manual | testes de unidade, Android lint, APK de depuração, APK de lançamento reduzido, verificação do APK; permissões somente leitura |
| **CI** (`.github/workflows/ci.yml`), job `release` | manual | testes, lint, APK de versão assinado ou não assinado, verificação, soma de verificação, versão do GitHub opcional `v<versionName>` |

Todas as ações de terceiros são fixadas em um commit e atualizadas semanalmente pelo Dependabot, junto com as dependências do Gradle. Os dois trabalhos executam `tools/ci.sh`, que também compila o motor em Rust e compara suas respostas com a referência em Kotlin.

### Usando o aplicativo
1. **Explorar** → abra um vídeo (ou cole um link na página inicial) → toque em **Baixar**.
2. Escolha uma qualidade na lista, opcionalmente **corte**, adicione **legendas** e depois **Baixar**.
   Toque em uma etiqueta em **Predefinições** para aplicar um conjunto de opções salvo, ou **Salvar predefinição** para guardar as opções atuais.
3. Acompanhe o progresso em **Downloads** (medidor de velocidade, controles por arquivo). Os arquivos concluídos aparecem em **Baixados** e na sua galeria (`Movies/YtClip`, `Music/YtClip`).

### Configurações
Qualidade padrão · metadados, capítulos e capa · padrão do nome do arquivo · dividir por capítulos · nomes de arquivo seguros · formatos de legenda e miniatura · legendas automáticas · capa quadrada · categorias do SponsorBlock · pasta de downloads · downloads turbo · downloads simultâneos · conexões por download · limite de velocidade · perguntar antes de baixar · somente Wi-Fi · nova tentativa automática · corte preciso · lembrar opções por site · conta do Google · opções extras do yt-dlp · proxy · **versão do motor e atualização** · fragmentos paralelos · oferecer baixar os links copiados · atualizações automáticas do motor · notificar quando um download terminar · forçar IPv4 · ignorar a verificação de certificados (com confirmação) · pausar em redes com dados limitados · agente de usuário · cabeçalhos HTTP personalizados · janela de agendamento de downloads · cliente do reprodutor do YouTube · ID de sincronização de dados · argumentos extras do extrator do YouTube · canal de atualização do yt-dlp · sem arquivos parciais · ler playlists por completo · registro de downloads · limpar arquivos temporários · histórico · backup das configurações · novidades.
O tema, a cor de destaque e as animações são escolhidos com o botão da paleta em Explorar ou nas Configurações; as configurações podem ser pesquisadas, e o idioma do aplicativo (o do sistema ou um dos dez idiomas) é escolhido nas Configurações.

### Solução de problemas
- **Os downloads pararam e a notificação diz que o Android os pausou.** O Android 15 limita o trabalho em segundo plano a seis horas. O YtClip deixa a fila em espera, avisa você e continua quando você reabre o aplicativo.
- **Um download diz "Aguardando…".** Ele está aguardando a janela de agendamento, o Wi-Fi ou uma rede sem limite de dados. Toque nele e escolha **Baixar agora** para começar mesmo assim.
- **O aplicativo foi fechado e a fila parece vazia.** Abra a aba **Downloads**: a fila salva é restaurada quando o motor é iniciado.
- **O primeiro download demora mais.** O motor é iniciado e aquecido em segundo plano; a lista de qualidades é lida do reprodutor do YouTube em cerca de um segundo. Configurações → *Motor de download* mostra a versão do yt-dlp e a atualiza.
- **Falta uma qualidade.** A lista vem do reprodutor do YouTube em cerca de um segundo; quando essa resposta lista apenas alguns formatos, a lista completa da leitura do yt-dlp a substitui assim que fica pronta.
- **Um download falhou.** O YtClip tenta novamente em três etapas (rica → direta segura → modo de compatibilidade de arquivo único), reinicia de forma limpa e trata legendas indisponíveis ou com limite de taxa como não fatais. Se o corte do clipe pelo FFmpeg falhar, um cortador do dispositivo por cópia de fluxo é tentado para arquivos compatíveis; ele pode começar no próximo quadro-chave e ser menos preciso. Se ainda falhar, toque no item em **Downloads** para ver o registro completo (copie / compartilhe).
- **O Google recusa o login dentro do aplicativo.** Use *Importar cookies.txt* do seu navegador.
- **O modo turbo não funciona em um site.** O YtClip tenta novamente automaticamente sem ele; você também pode desativá-lo nas Configurações.
- **Mantenha o motor atualizado** (Configurações → Motor de download). As versões recentes do yt-dlp também corrigem um problema de segurança relacionado ao aria2c.

### Como funciona
A interface (`MainActivity` e seus arquivos de recursos) se comunica com `DL`, um motor que abrange todo o processo e é dono da fila, do cache de metadados, das novas tentativas, dos cookies e do salvamento no MediaStore. O `DL` executa o **youtubedl-android** (yt-dlp + Python + QuickJS) com **FFmpeg** e **aria2c**, e mantém um serviço em primeiro plano ativo enquanto há downloads. Como o motor vive durante todo o processo, girar o celular ou mudar o tema nunca interrompe um download. A lista de qualidades é lida diretamente da API do reprodutor do YouTube, com os mesmos clientes de reprodutor que o yt-dlp usa por padrão, e uma única leitura do yt-dlp, compartilhada pelo painel e pelo download, fornece os fluxos exatos. A aba de configurações, a aba de downloads e o reprodutor integrado são descritos pelo núcleo em Rust como uma árvore de elementos e desenhados por `Renderer.kt`; cada toque volta ao núcleo.

```
app/src/main/java/com/khaledmmg/ytclip/
  MainActivity.kt      ciclo de vida, navegação, área de transferência, relatório de falha
  BrowseTab.kt         navegador, sugestões de pesquisa, diálogos de tema e conta
  DownloadSheet.kt     lista de qualidades, ferramentas de corte, legendas, predefinições, playlists
  DownloadsPane.kt     o que a aba de downloads lê do dispositivo: os arquivos da biblioteca, suas imagens e detalhes
  Renderer.kt          desenha as telas e o reprodutor que o núcleo em Rust descreve
  PlayerView.kt        a imagem do reprodutor integrado (MediaPlayer + SurfaceView)
  Core.kt, Res.kt      a ponte para o núcleo em Rust; os recursos que ele nomeia (escritos por tools/gen_res.py)
  Done.kt, Sites.kt    memória de vídeos baixados, sites personalizados
  Ui.kt                pequenos utilitários de interface
  Downloader.kt        objeto DL: controle da fila, serviço em primeiro plano, cookies, inicialização e atualização do motor
  QueueStore.kt        salvamento e restauração da fila, limpeza de sobras
  EngineOptions.kt     opções do yt-dlp compartilhadas por todas as requisições
  InfoJobs.kt          leituras de metadados e playlists
  TaskRunner.kt        um download: novas tentativas, progresso, velocidade, corte
  MediaStoreSave.kt    gravação do arquivo concluído em Movies/ ou Music/
  Notifier.kt          notificações de progresso e de "salvo"
  KeepAliveService.kt  serviço em primeiro plano
  ResumeJob.kt         traz o motor de volta quando o processo foi encerrado ou o telefone reiniciou
  Background.kt        isenção da otimização de bateria
  Presets.kt, Util.kt, ExtraArgs.kt, Qualities.kt, FastMeta.kt, SpeedGraphView.kt
app/src/test/          testes de unidade dos utilitários puros (executados com ./gradlew testDebugUnitTest)
app/src/engine/        o motor: Rust via JNI, com a referência em Kotlin como alternativa
tools/verify_apk.py    verificações do APK executadas por tools/ci.sh
tools/ci.sh           o único comando que a CI executa: verificações, motor em Rust, APK de depuração ou de versão
tools/gen_strings.py   grava values/strings.xml e values-<idioma>/strings.xml (dez idiomas) a partir de tools/strings/*.tsv
tools/gen_res.py       escreve Res.kt e res/values/ids.xml a partir dos ids e textos que o núcleo em Rust usa
tools/install_test.sh  instala o APK em um emulador ou aparelho e verifica que suas telas abrem
rust/ytclip-engine/    o porte em Rust da referência e sua ponte JNI; core/screen/ descreve as telas
```

### Privacidade
Sem análises, sem anúncios, sem servidor. As chamadas de rede vão apenas para:

- os sites que você navega e de onde baixa;
- os endpoints públicos de sugestões e oEmbed do YouTube (sugestões de pesquisa, prévias instantâneas), a página de visualização móvel (duração do vídeo) e o endpoint do reprodutor do YouTube (a lista rápida de formatos);
- SponsorBlock, somente quando o SponsorBlock está ativado;
- GitHub, para verificação e download de atualizações do motor de download.

Os cookies são armazenados apenas no seu dispositivo e são enviados apenas aos sites aos quais pertencem. Os backups do sistema estão desativados para o aplicativo, portanto seus cookies do Google nunca são copiados para a nuvem nem para outro dispositivo, e um arquivo de backup das configurações nunca os contém. Um relatório de falha é gravado no armazenamento privado do aplicativo e só sai do dispositivo se você o compartilhar.

<a name="legal-pt"></a>
### Aviso legal
Baixe apenas conteúdo que você possui ou que tem permissão para baixar. Respeite os termos de serviço dos sites que você usa e a legislação do seu país.

O YtClip não é afiliado, endossado nem patrocinado pelo YouTube ou por qualquer outro site do qual possa baixar. Baixar de um site pode violar seus termos de serviço, a menos que o conteúdo seja oferecido para download lá, esteja em domínio público ou você tenha a permissão do titular dos direitos. Os desenvolvedores não hospedam, indexam nem distribuem nenhum conteúdo, e não fornecem acesso a nenhum conteúdo. Você é o único responsável por como usa o aplicativo.

### Créditos e licença
[yt-dlp](https://github.com/yt-dlp/yt-dlp) · [youtubedl-android](https://github.com/yausername/youtubedl-android) · [FFmpeg](https://ffmpeg.org) · [aria2](https://aria2.github.io) · [QuickJS](https://bellard.org/quickjs/) · [Material Components](https://github.com/material-components/material-components-android) · [AndroidX RecyclerView](https://developer.android.com/jetpack/androidx/releases/recyclerview)

O YtClip é software livre sob a [Licença Pública Geral GNU v3.0](LICENSE). As licenças dos componentes incluídos estão listadas em [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

### Registro de alterações (recentes)
- **13.5** — manutenção: as ferramentas de compilação estão atualizadas (Gradle 9.9.4, a ação de configuração do Gradle 6.5.0) e a biblioteca JSON dos testes (org.json 20261213); o aplicativo em si não muda.
- **13.4** — a aba de downloads (a fila, a biblioteca e o medidor de velocidade) é descrita pelo núcleo em Rust como a aba de configurações e o reprodutor integrado, e desenhada por `Renderer.kt`; cada toque volta ao núcleo.
- **13.3** — o reprodutor integrado é descrito pelo núcleo em Rust como a aba de configurações e desenhado pelo mesmo renderizador sobre as outras telas (reproduzir e pausar, a posição, a velocidade, os controles, tela cheia, compartilhar); sair do aplicativo pausa o arquivo e voltar continua, e Voltar fecha primeiro o reprodutor. A janela de download mostra as qualidades na hora: a lista vem da API do reprodutor do YouTube, com os tamanhos reais assim que são lidos, e o yt-dlp só é consultado quando ela não respondeu.
- **13.2** — a aba de configurações e a barra com as três abas são descritas pelo núcleo em Rust como uma árvore de elementos e desenhadas por `Renderer.kt`; cada toque volta ao núcleo; o teste de instalação percorre as telas em um emulador.
- **13.1** — toda regra que não é uma tela vive no núcleo em Rust: a fila e seu arquivo, as predefinições, o histórico, o registro, a lista de arquivos concluídos, os sites personalizados, o backup das configurações e as estatísticas; Configurações → Sobre mostra o que o autoteste do núcleo encontrou na inicialização.
- **13** — a lógica começa a passar para Rust: o novo núcleo responde a um comando JSON por vez, lido e escrito com o leitor e o gravador JSON do próprio Android.
- **12.1** — corrige o travamento ao iniciar o aplicativo na versão de lançamento (o redutor havia removido um código de que o downloader precisa para descompactar seus arquivos); agora as configurações mostram o resultado do autoteste do motor Rust.
- **12.0** — versão de manutenção: o motor Rust integrado foi reconstruído com a biblioteca jni 0.22 mais recente; nada muda na tela.
- **11.1** — todas as qualidades aparecem em poucos segundos (a lista rápida agora usa os mesmos clientes de reprodutor do YouTube que o padrão do yt-dlp, e a segunda leitura, mais lenta, foi eliminada); miniaturas na fila e na biblioteca; novo ícone do aplicativo; a interface é traduzida para os dez idiomas mais falados (inglês, chinês, híndi, espanhol, árabe, francês, bengali, português, russo e urdu).
- **11.0** — reprodutor integrado (velocidade, tela cheia, compartilhamento); filtros da biblioteca, seleção múltipla e detalhes do arquivo; ferramentas da fila (executar em seguida, tentar novamente / limpar as com falha, tamanho restante e tempo estimado); nome de arquivo personalizado, aviso de duplicidade e áudio com um toque; sites personalizados, navegação anônima e capturador de links da página; compartilhar ou importar vários links; busca nas configurações, idioma do aplicativo, estatísticas e exportação do histórico em CSV; novo atalho "Colar e baixar áudio"; cadeia de ferramentas atualizada (Gradle 9.9.3, Android Gradle Plugin 9.5.3, Kotlin 2.4.21, appcompat 1.8.0) e assinatura de versão corrigida.
- **10.0** — a fila de downloads é salva no dispositivo e restaurada depois que o Android fecha o aplicativo; o limite de seis horas em segundo plano do Android 15 é tratado (os downloads pausam e continuam quando você reabre o YtClip); toque em um download aguardando para iniciá-lo agora; os arquivos ficam ocultos da galeria até estarem completos e os arquivos temporários restantes são limpos; seus cookies do Google nunca são incluídos nos backups do sistema; novas configurações (janela de agendamento, proxy, cabeçalhos personalizados, dividir por capítulos, registro e histórico de downloads, backup das configurações); predefinições e memória por site; interface em árabe com layout da direita para a esquerda; "ignorar a verificação de certificados" pede confirmação e desativa o solucionador do YouTube baixado enquanto está ativo; as listas redesenham apenas o que mudou; as versões de lançamento são reduzidas com R8 e podem ser assinadas; o código é dividido em arquivos menores, com testes de unidade e CI.
- **9.1** — corrige os campos de tempo de corte atrasados e adiciona um selo de duração do clipe; adiciona um retorno limpo de download em três etapas e legendas não fatais; mede a velocidade a partir do crescimento real do arquivo (incluindo turbo e clipes), estima o tempo restante quando há informação de tamanho e adiciona um corte por cópia de fluxo do dispositivo para mídia compatível.
- **9.0** — paletas vivas + tema Automático, novo ícone do aplicativo, configurações agrupadas, barra de Download fixa, medidor de velocidade ao vivo, sugestões de pesquisa e pesquisas recentes, renomeação, aviso de pouco armazenamento, nova tentativa automática, atalhos do inicializador, leituras mais rápidas (detalhes mais leves, pré-carregamento de links, padrões mais rápidos).
- **8.0** — cache persistente do yt-dlp (corrige leituras de vários minutos), tamanhos precisos que levam em conta o corte, capa incorporada, ícones refinados.
- **7.x** — turbo com aria2c, playlists, links em lote, SponsorBlock, relator de falhas, lista de qualidades no estilo SnapTube.
