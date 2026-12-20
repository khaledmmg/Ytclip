<div align="center">

# YtClip

**Téléchargez, découpez et conservez vidéos et audio — rapidement, proprement, et entièrement à vous.**
Un téléchargeur Android haut de gamme basé sur yt-dlp · FFmpeg · aria2c

[English](README.md) · [العربية](README.ar.md) · [中文](README.zh.md) · [हिन्दी](README.hi.md) · [Español](README.es.md) · **Français** · [বাংলা](README.bn.md) · [Português](README.pt.md) · [Русский](README.ru.md) · [اردو](README.ur.md)

</div>

> **Mention légale.** YtClip est un outil à usage général. Ne téléchargez que ce que vous possédez ou ce que vous êtes
> autorisé à télécharger, et respectez les conditions d'utilisation des sites que vous fréquentez ainsi que la loi de
> votre pays. Voir [Mention légale](#legal-fr).

---

### Pourquoi YtClip
YtClip associe la puissance de **yt-dlp** à une interface conçue comme une application iOS/Material moderne :
une liste complète des formats avec des tailles exactes, un outil de découpe précis, un compteur de vitesse en direct,
la gestion de la file et un navigateur intégré — le tout dans un seul APK, sans publicité et sans compte obligatoire.

### Points forts
| | |
|---|---|
| **Naviguer et télécharger** | Navigateur intégré (YouTube, Facebook, Instagram, TikTok, X) avec un bouton **Télécharger** en un toucher, blocage des publicités et des traqueurs, et détection des liens depuis le presse-papiers, Partager et « Ouvrir avec ». Ajoutez vos propres sites, naviguez en **navigation privée** (sans cookies, sans historique, sans recherches enregistrées) et **récupérez tous les liens vidéo** d'une page. |
| **Liste de qualités intelligente** | Toutes les qualités réelles de 144p à **4K**, plus **M4A / MP3 128K / MP3 320K**, chacune avec une estimation de taille honnête (la taille du fichier qui sera réellement téléchargé). La liste complète apparaît en quelques secondes. |
| **Découpe précise** | Deux modes : un **curseur** de plage avec des réglages de ±1 s / ±10 s et des préréglages, ou la **saisie** heures:minutes:secondes. Les tailles se mettent à jour en direct pour l'extrait, et la fenêtre affiche *"Clip 0:45 of 3:10:40 · about 34 MB"*. |
| **Préréglages et mémoire par site** | Enregistrez votre qualité, vos sous-titres et vos extras favoris dans un **préréglage** et appliquez-le en un toucher. YtClip mémorise aussi les dernières options utilisées sur chaque site et les présélectionne. |
| **Pochette et miniatures** | La miniature est toujours intégrée comme pochette (aucun fichier image qui traîne). Le titre, les chapitres et les métadonnées sont également intégrés. Les miniatures sont affichées pour les téléchargements de la file et pour les fichiers enregistrés. |
| **Sous-titres et traduction** | En option : langue d'origine, anglais, arabe, français, espagnol ou tout code de langue — y compris les sous-titres traduits automatiquement par YouTube. Intégrez-les à la vidéo ou enregistrez-les en `.srt`. Ou téléchargez uniquement les sous-titres. |
| **Téléchargements turbo** | aria2c avec jusqu'à 16 connexions par fichier, file en parallèle (1 à 3 à la fois), limite de vitesse, repli automatique sécurisé et **nouvelle tentative automatique** lorsque la connexion est interrompue. |
| **Compteur de vitesse en direct** | Vitesse totale, pointe et moyenne avec un graphique en direct dans l'onglet Téléchargements, vitesse et temps restant par fichier, et vitesse dans la notification. |
| **Une file qui survit** | Mettez en pause / reprenez / annulez chaque téléchargement, *Tout mettre en pause*, *Tout annuler*, téléchargement en arrière-plan avec notification persistante, reprise à partir des fichiers partiels. La file est enregistrée sur l'appareil et revient si Android ferme l'application. Appui long sur un téléchargement pour **le lancer ensuite** ; **réessayez** ou **effacez** les téléchargements échoués ; voyez ce qu'il reste et combien de temps cela prendra. |
| **Démarrer maintenant** | Un téléchargement qui attend la plage programmée, le Wi-Fi ou un réseau sans limite de données peut être lancé immédiatement en un toucher. |
| **Playlists et lots** | Choisissez des vidéos dans une playlist, collez plusieurs liens à la fois, partagez plusieurs liens vers YtClip ou importez des liens depuis un fichier texte. Mode en un toucher en option (sans fenêtre). |
| **SponsorBlock** | Découpez éventuellement les segments sponsorisés, les intros et les outros. |
| **Bibliothèque** | Recherchez, filtrez (vidéo / audio / sous-titres), triez, renommez, partagez, supprimez ; miniatures, libellés `720P \| durée` et badges **CC** ; totaux de stockage. Touchez un fichier pour le lire, appui long pour sélectionner plusieurs fichiers, et ouvrez les **détails** pour le type, la taille, la durée, la résolution, le débit et la date. |
| **Lecteur intégré** | Lit un fichier téléchargé dans l'application : lecture / pause, barre de progression, vitesse (0,5× à 2×), plein écran et partage. |
| **Nommez-le, et ne téléchargez jamais deux fois** | Saisissez le nom du fichier dans la fenêtre de téléchargement ; la fenêtre vous avertit lorsque la vidéo a déjà été téléchargée. |
| **Statistiques et export** | Statistiques de téléchargement (aujourd'hui, 7 derniers jours, vidéo / audio, taille de la bibliothèque) et historique des téléchargements dans un fichier CSV. |
| **Recherche dans les paramètres et langue** | Recherchez dans les paramètres et choisissez la langue de l'application : celle du système ou l'une des dix langues les plus parlées (anglais, chinois, hindi, espagnol, arabe, français, bengali, portugais, russe et ourdou). |
| **Thèmes** | 4 arrière-plans + **Automatique** (suit le système) × 10 couleurs d'accentuation vives, animations discrètes (désactivables). |
| **Dix langues et RTL** | Toute l'interface est traduite dans les dix langues les plus parlées et s'affiche de droite à gauche lorsque votre téléphone utilise l'arabe ou l'ourdou. |
| **Compte Google** | Connectez-vous dans l'application (ou importez `cookies.txt`) pour les vidéos avec limite d'âge et les vérifications anti-robot. Les cookies sont stockés uniquement sur votre appareil. |
| **Finitions pro** | Avertissement de stockage faible, raccourcis du lanceur (*Coller et télécharger*, *Coller et télécharger l'audio*, *Téléchargements*), rapport de plantage au prochain lancement, journal complet des erreurs des téléchargements échoués, journal des modifications dans l'application. |

### Installation

**Depuis une version publiée (le plus simple)**

1. Ouvrez la page **Releases** du dépôt et téléchargez le dernier `app-release.apk` avec `sha256sums.txt`.
2. Vérifiez le téléchargement (recommandé) : `sha256sum -c sha256sums.txt`.
3. Installez l'APK : autorisez les « sources inconnues » et choisissez *Installer quand même* si Play Protect vous avertit au sujet du développeur.

YtClip nécessite **Android 10 (API 29) ou plus récent** sur un appareil **arm64-v8a**.

**Compiler dans le cloud (sans Android Studio)**

1. Forkez ce dépôt sur GitHub (ou poussez-le vers votre propre dépôt).
2. Ouvrez **Actions → CI → Run workflow**. Le workflow exécute les tests unitaires et Android lint, compile l'APK de version réduit, le vérifie et écrit sa somme de contrôle SHA-256.
3. Avec *publish* activé, une **Release** GitHub étiquetée `v<version>` est créée avec l'APK signé, la somme de contrôle et le rapport de vérification. Avec *publish* désactivé, téléchargez l'APK depuis les **Artifacts** de l'exécution (`ytclip-release-apk`).
4. Le workflow **CI** s'exécute à chaque push et pull request et conserve un APK de débogage (`ytclip-debug-apk`) pendant 7 jours.

**Compiler sur votre ordinateur**

```bash
git clone <repository-url>
cd YtClip
tools/ci.sh                     # every check CI runs, a debug APK and the shrunk release APK
tools/ci.sh --release           # the same, and a signed release APK in build/dist/
```

Prérequis : JDK 17 et le SDK Android (compile SDK 36 avec build-tools). Gradle 9.9.3 provient du wrapper (Android Gradle Plugin 9.5.3, Kotlin 2.5.0), et son téléchargement est vérifié avec la somme de contrôle SHA-256 officielle. `tools/ci.sh` a aussi besoin de Rust (avec la cible `aarch64-linux-android`), de cargo-ndk et d'un NDK : il compile le moteur Rust pour les tests et pour l'APK.

*Signature.* Android refuse d'installer un paquet non signé, donc l'APK de version est toujours signé. Sans clé de votre part, il est signé avec la clé de développement publique de `keystore/ytclip-dev.p12` : toute personne pouvant lire le dépôt peut compiler un APK qu'Android accepterait comme mise à jour de YtClip. Pour une vraie version, créez votre propre clé (`keytool -genkeypair -v -keystore ytclip-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias ytclip`), gardez-la privée, et définissez ces variables d'environnement avant `tools/ci.sh --release` ou ajoutez les secrets correspondants du dépôt au workflow **CI** :

| Variable d'environnement | Secret GitHub | Signification |
|---|---|---|
| `YTCLIP_KEYSTORE_FILE` | `YTCLIP_KEYSTORE_BASE64` (base64 du keystore) | fichier keystore |
| `YTCLIP_KEYSTORE_PASSWORD` | `YTCLIP_KEYSTORE_PASSWORD` | mot de passe du keystore |
| `YTCLIP_KEY_ALIAS` | `YTCLIP_KEY_ALIAS` | alias de la clé |
| `YTCLIP_KEY_PASSWORD` | `YTCLIP_KEY_PASSWORD` | mot de passe de la clé |

Un APK signé avec votre propre clé ne peut pas mettre à jour un APK signé avec la clé de développement : désinstallez YtClip une fois avant de changer.

*Émulateur / x86_64.* L'APK ne contient que des bibliothèques natives `arm64-v8a`. Pour un émulateur x86_64, compilez les deux ABI :

```bash
YTCLIP_ABIS=arm64-v8a,x86_64 tools/ci.sh
```

### Workflows

| Workflow | Quand | Ce qu'il fait |
|---|---|---|
| **CI** (`.github/workflows/ci.yml`), job `verify` | push et pull request sur `main`, ou manuel | tests unitaires, Android lint, APK de débogage, APK de publication réduit, vérification de l'APK ; permissions en lecture seule |
| **CI** (`.github/workflows/ci.yml`), job `release` | manuel | tests, lint, APK de version signé/non signé, vérification, somme de contrôle, version GitHub facultative `v<versionName>` |

Toutes les actions tierces sont épinglées à un commit et mises à jour chaque semaine par Dependabot, avec les dépendances Gradle. Les deux jobs exécutent `tools/ci.sh`, qui compile aussi le moteur Rust et compare ses réponses à la référence Kotlin.

### Utiliser l'application
1. **Explorer** → ouvrez une vidéo (ou collez un lien sur l'accueil) → touchez **Télécharger**.
2. Choisissez une qualité dans la liste, éventuellement **découpez**, ajoutez des **sous-titres**, puis **Télécharger**.
   Touchez une puce sous **Préréglages** pour appliquer un ensemble d'options enregistré, ou **Enregistrer le préréglage** pour conserver les options actuelles.
3. Suivez la progression dans **Téléchargements** (compteur de vitesse, commandes par fichier). Les fichiers terminés apparaissent sous **Téléchargés** et dans votre galerie (`Movies/YtClip`, `Music/YtClip`).

### Paramètres
Qualité par défaut · métadonnées, chapitres et pochette · modèle de nom de fichier · diviser par chapitres · noms de fichiers sûrs · formats des sous-titres et de la miniature · sous-titres automatiques · pochette carrée · catégories SponsorBlock · dossier de téléchargement · téléchargements turbo · téléchargements simultanés · connexions par téléchargement · limite de vitesse · demander avant de télécharger · Wi-Fi uniquement · nouvelle tentative automatique · découpe précise · mémoriser les options par site · compte Google · options yt-dlp supplémentaires · proxy · **version du moteur et mise à jour** · fragments parallèles · proposer de télécharger les liens copiés · mises à jour automatiques du moteur · notifier à la fin d'un téléchargement · forcer IPv4 · ignorer la vérification des certificats (avec confirmation) · mettre en pause sur les réseaux à données limitées · agent utilisateur · en-têtes HTTP personnalisés · plage de programmation des téléchargements · client de lecture YouTube · ID de synchronisation des données · arguments supplémentaires de l'extracteur YouTube · canal de mise à jour de yt-dlp · pas de fichiers partiels · lire les playlists en entier · journal des téléchargements · supprimer les fichiers temporaires · historique · sauvegarde des paramètres · nouveautés.
Le thème, la couleur d'accentuation et les animations se choisissent avec le bouton de palette dans Explorer ou dans les Paramètres ; les paramètres sont consultables par recherche, et la langue de l'application (celle du système ou l'une des dix langues) se choisit dans les Paramètres.

### Dépannage
- **Les téléchargements se sont arrêtés et la notification indique qu'Android les a mis en pause.** Android 15 limite le travail en arrière-plan à six heures. YtClip met la file en attente, vous prévient et continue lorsque vous rouvrez l'application.
- **Un téléchargement indique « En attente… ».** Il attend la plage programmée, le Wi-Fi ou un réseau sans limite de données. Touchez-le et choisissez **Télécharger maintenant** pour démarrer quand même.
- **L'application a été fermée et la file semble vide.** Ouvrez l'onglet **Téléchargements** : la file enregistrée est restaurée une fois le moteur démarré.
- **Le premier téléchargement prend plus de temps.** Le moteur démarre et se prépare en arrière-plan ; la liste des qualités est lue depuis le lecteur YouTube en une seconde environ. Paramètres → *Moteur de téléchargement* affiche la version de yt-dlp et la met à jour.
- **Une qualité manque.** La liste provient du lecteur YouTube en une seconde environ ; lorsque cette réponse ne mentionne que quelques formats, la liste complète issue de la lecture yt-dlp la remplace dès qu'elle est prête.
- **Un téléchargement a échoué.** YtClip réessaie en trois étapes (riche → directe sécurisée → mode de compatibilité à fichier unique), redémarre proprement et traite l'indisponibilité ou la limitation des sous-titres comme non bloquante. Si la découpe de l'extrait par FFmpeg échoue, un outil de découpe par copie de flux de l'appareil est essayé pour les fichiers compatibles ; il peut commencer à l'image clé suivante et être moins précis. Si cela échoue encore, touchez l'élément dans **Téléchargements** pour voir le journal complet (copiez-le / partagez-le).
- **Google refuse la connexion dans l'application.** Utilisez plutôt *Importer cookies.txt* depuis votre navigateur.
- **Le mode turbo ne fonctionne pas sur un site.** YtClip réessaie automatiquement sans lui ; vous pouvez aussi le désactiver dans les Paramètres.
- **Gardez le moteur à jour** (Paramètres → Moteur de téléchargement). Les versions récentes de yt-dlp corrigent aussi un problème de sécurité lié à aria2c.

### Comment ça marche
L'interface (`MainActivity` et ses fichiers de fonctionnalités) dialogue avec `DL`, un moteur à l'échelle du processus qui possède la file, le cache des métadonnées, les nouvelles tentatives, les cookies et l'enregistrement dans MediaStore. `DL` exécute **youtubedl-android** (yt-dlp + Python + QuickJS) avec **FFmpeg** et **aria2c**, et maintient un service au premier plan tant que des téléchargements sont en cours. Comme le moteur vit pendant tout le processus, tourner le téléphone ou changer de thème n'interrompt jamais un téléchargement. La liste des qualités est lue directement depuis l'API du lecteur YouTube, avec les mêmes clients de lecture que ceux utilisés par défaut par yt-dlp, et une seule lecture yt-dlp, partagée par la fenêtre et le téléchargement, fournit les flux exacts. L'onglet des paramètres, l'onglet des téléchargements et le lecteur intégré sont décrits par le cœur Rust sous forme d'arbre d'éléments et dessinés par `Renderer.kt` ; chaque appui revient au cœur.

```
app/src/main/java/com/khaledmmg/ytclip/
  MainActivity.kt      cycle de vie, navigation, presse-papiers, rapport de plantage
  BrowseTab.kt         navigateur, suggestions de recherche, boîtes de dialogue de thème et de compte
  DownloadSheet.kt     liste des qualités, outils de découpe, sous-titres, préréglages, playlists
  DownloadsPane.kt     ce que l'onglet des téléchargements lit sur l'appareil : les fichiers de la bibliothèque, leurs images et leurs détails
  Renderer.kt          dessine les écrans et le lecteur que décrit le cœur Rust
  PlayerView.kt        l'image du lecteur intégré (MediaPlayer + SurfaceView)
  Core.kt, Res.kt      le pont vers le cœur Rust ; les ressources qu'il nomme (écrites par tools/gen_res.py)
  Done.kt, Sites.kt    mémoire des vidéos téléchargées, sites personnalisés
  Ui.kt                petits utilitaires d'interface
  Downloader.kt        objet DL : contrôle de la file, service au premier plan, cookies, démarrage et mise à jour du moteur
  QueueStore.kt        enregistrement et restauration de la file, nettoyage des restes
  EngineOptions.kt     options yt-dlp partagées par toutes les requêtes
  InfoJobs.kt          lectures des métadonnées et playlists
  TaskRunner.kt        un téléchargement : nouvelles tentatives, progression, vitesse, découpe
  MediaStoreSave.kt    écriture du fichier terminé dans Movies/ ou Music/
  Notifier.kt          notifications de progression et « enregistré »
  KeepAliveService.kt  service au premier plan
  ResumeJob.kt         relance le moteur quand le processus a été tué ou que le téléphone a redémarré
  Background.kt        exemption de l'optimisation de la batterie
  Presets.kt, Util.kt, ExtraArgs.kt, Qualities.kt, FastMeta.kt, SpeedGraphView.kt
app/src/test/          tests unitaires des utilitaires purs (exécutés avec ./gradlew testDebugUnitTest)
app/src/engine/        le moteur : Rust via JNI, avec la référence Kotlin en repli
tools/verify_apk.py    vérifications de l'APK exécutées par tools/ci.sh
tools/ci.sh           la seule commande exécutée par la CI : vérifications, moteur Rust, APK de débogage ou de version
tools/gen_strings.py   écrit values/strings.xml et values-<langue>/strings.xml (dix langues) à partir de tools/strings/*.tsv
tools/gen_res.py       écrit Res.kt et res/values/ids.xml à partir des identifiants et des textes qu'utilise le cœur Rust
tools/install_test.sh  installe l'APK sur un émulateur ou un appareil et vérifie que ses écrans s'ouvrent
rust/ytclip-engine/    le portage Rust de la référence et son pont JNI ; core/screen/ décrit les écrans
```

### Confidentialité
Pas d'analyse, pas de publicité, pas de serveur. Les appels réseau vont uniquement vers :

- les sites que vous parcourez et depuis lesquels vous téléchargez ;
- les points d'accès publics de suggestions et oEmbed de YouTube (suggestions de recherche, aperçus instantanés), la page de visionnage mobile (durée de la vidéo) et le point d'accès du lecteur YouTube (la liste rapide des formats) ;
- SponsorBlock, uniquement lorsque SponsorBlock est activé ;
- GitHub, pour la vérification et le téléchargement des mises à jour du moteur de téléchargement.

Les cookies sont stockés uniquement sur votre appareil et ne sont envoyés qu'aux sites auxquels ils appartiennent. Les sauvegardes système sont désactivées pour l'application : vos cookies Google ne sont jamais copiés dans le cloud ni vers un autre appareil, et un fichier de sauvegarde des paramètres n'en contient jamais. Un rapport de plantage est écrit dans le stockage privé de l'application et ne quitte l'appareil que si vous le partagez.

<a name="legal-fr"></a>
### Mention légale
Ne téléchargez que ce que vous possédez ou ce que vous êtes autorisé à télécharger. Respectez les conditions d'utilisation des sites que vous fréquentez et la loi de votre pays.

YtClip n'est ni affilié à YouTube ni à aucun autre site depuis lequel il peut télécharger, et n'est ni approuvé ni sponsorisé par eux. Le téléchargement depuis un site peut enfreindre ses conditions d'utilisation, sauf si le contenu y est proposé au téléchargement, relève du domaine public ou si vous avez l'autorisation du titulaire des droits. Les développeurs n'hébergent, n'indexent ni ne distribuent aucun contenu, et ne donnent accès à aucun contenu. Vous êtes seul responsable de la manière dont vous utilisez l'application.

### Crédits et licence
[yt-dlp](https://github.com/yt-dlp/yt-dlp) · [youtubedl-android](https://github.com/yausername/youtubedl-android) · [FFmpeg](https://ffmpeg.org) · [aria2](https://aria2.github.io) · [QuickJS](https://bellard.org/quickjs/) · [Material Components](https://github.com/material-components/material-components-android) · [AndroidX RecyclerView](https://developer.android.com/jetpack/androidx/releases/recyclerview)

YtClip est un logiciel libre sous licence [GNU General Public License v3.0](LICENSE). Les licences des composants inclus sont répertoriées dans [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

### Journal des modifications (récentes)
- **13.5** — maintenance : les outils de compilation sont à jour (Gradle 9.9.4, l'action de configuration Gradle 6.5.0) et la bibliothèque JSON des tests (org.json 20261213) ; l'application elle-même ne change pas.
- **13.4** — l'onglet des téléchargements (la file, la bibliothèque et le compteur de vitesse) est décrit par le cœur Rust comme l'onglet des paramètres et le lecteur intégré, et dessiné par `Renderer.kt` ; chaque appui revient au cœur.
- **13.3** — le lecteur intégré est décrit par le cœur Rust comme l'onglet des paramètres et dessiné par le même moteur de rendu au-dessus des autres écrans (lecture et pause, la position, la vitesse, les commandes, le plein écran, le partage) ; quitter l'application met le fichier en pause et y revenir le reprend, et Retour ferme d'abord le lecteur. La fenêtre de téléchargement affiche les qualités tout de suite : la liste vient de l'API du lecteur YouTube, avec les tailles réelles dès qu'elles sont lues, et yt-dlp n'est interrogé que lorsque celle-ci n'a pas répondu.
- **13.2** — l'onglet des paramètres et la barre des trois onglets sont décrits par le cœur Rust sous forme d'arbre d'éléments et dessinés par `Renderer.kt` ; chaque appui revient au cœur ; le test d'installation parcourt les écrans sur un émulateur.
- **13.1** — toute règle qui n'est pas un écran vit dans le cœur Rust : la file et son fichier, les préréglages, l'historique, le journal, la liste des fichiers terminés, les sites personnalisés, la sauvegarde des paramètres et les statistiques ; Paramètres → À propos affiche ce que l'autotest du cœur a trouvé au démarrage.
- **13** — la logique commence à passer à Rust : le nouveau cœur répond à une commande JSON à la fois, lue et écrite avec le lecteur et l'écrivain JSON d'Android.
- **12.1** — correction du plantage au démarrage de l'application dans la version de publication (le réducteur avait supprimé du code dont le téléchargeur a besoin pour décompresser ses fichiers) ; les paramètres affichent maintenant le résultat de l'autotest du moteur Rust.
- **12.0** — version de maintenance : le moteur Rust intégré a été reconstruit avec la bibliothèque jni 0.22 plus récente ; rien ne change à l'écran.
- **11.1** — toutes les qualités apparaissent en quelques secondes (la liste rapide utilise désormais les mêmes clients de lecture YouTube que ceux par défaut de yt-dlp, et la seconde lecture, plus lente, a disparu) ; miniatures dans la file et dans la bibliothèque ; nouvelle icône de l'application ; l'interface est traduite dans les dix langues les plus parlées (anglais, chinois, hindi, espagnol, arabe, français, bengali, portugais, russe et ourdou).
- **11.0** — lecteur intégré (vitesse, plein écran, partage) ; filtres de bibliothèque, sélection multiple et détails des fichiers ; outils de file (lancer ensuite, réessayer / effacer les échecs, taille restante et temps estimé) ; nom de fichier personnalisé, avertissement de doublon et audio en un toucher ; sites personnalisés, navigation privée et récupérateur de liens de page ; partage ou import de plusieurs liens ; recherche dans les paramètres, langue de l'application, statistiques et export de l'historique en CSV ; nouveau raccourci « Coller et télécharger l'audio » ; chaîne d'outils mise à jour (Gradle 9.9.3, Android Gradle Plugin 9.5.3, Kotlin 2.4.21, appcompat 1.8.0) et signature de version corrigée.
- **10.0** — la file de téléchargement est enregistrée sur l'appareil et restaurée après la fermeture de l'application par Android ; la limite de six heures en arrière-plan d'Android 15 est gérée (les téléchargements se mettent en pause et continuent lorsque vous rouvrez YtClip) ; touchez un téléchargement en attente pour le lancer maintenant ; les fichiers restent masqués dans la galerie jusqu'à ce qu'ils soient complets et les fichiers temporaires restants sont nettoyés ; vos cookies Google ne sont jamais inclus dans les sauvegardes système ; nouveaux paramètres (plage de programmation, proxy, en-têtes personnalisés, division par chapitres, journal et historique des téléchargements, sauvegarde des paramètres) ; préréglages et mémoire par site ; interface en arabe avec disposition de droite à gauche ; « ignorer la vérification des certificats » demande confirmation et désactive le solveur YouTube téléchargé tant qu'il est actif ; les listes ne redessinent que ce qui change ; les versions publiées sont réduites avec R8 et peuvent être signées ; le code est réparti en fichiers plus petits, avec tests unitaires et CI.
- **9.1** — corrige les champs de temps de découpe retardés et ajoute un badge de durée de l'extrait ; ajoute un repli de téléchargement propre en trois étapes et des sous-titres non bloquants ; mesure la vitesse à partir de la croissance réelle du fichier (y compris en turbo et pour les extraits), estime le temps restant lorsque la taille est connue et ajoute un repli de découpe par copie de flux de l'appareil pour les médias compatibles.
- **9.0** — palettes vives + thème Automatique, nouvelle icône de l'application, paramètres regroupés, barre de téléchargement épinglée, compteur de vitesse en direct, suggestions de recherche et recherches récentes, renommage, avertissement de stockage faible, nouvelle tentative automatique, raccourcis du lanceur, lectures plus rapides (détails allégés, prélecture des liens, valeurs par défaut plus rapides).
- **8.0** — cache yt-dlp persistant (corrige les lectures de plusieurs minutes), tailles précises tenant compte de la découpe, pochette intégrée, icônes raffinées.
- **7.x** — turbo aria2c, playlists, liens par lots, SponsorBlock, rapporteur de plantage, liste de qualités façon SnapTube.
