# Hermes Connector (Android)

Application Android (cible **Android 17 / API 37**, compatible Android 8.0+) pour discuter avec un
serveur [Hermes Agent](https://github.com/NousResearch/hermes-agent) via son **API server**
OpenAI-compatible, en réseau local ou à travers un tunnel **WireGuard** intégré.

## Fonctionnalités

- **Plusieurs profils** : chaque profil = un serveur Hermes (URL, clé API, modèle, instructions
  système, mode de connexion). Changement de profil d'un tap depuis la barre du haut.
- **Profils Hermes multiplexés** : champ « Profil Hermes » → requêtes envoyées sur `/p/<profil>/…`
  (option `gateway.multiplex_profiles` de la gateway). Vide = profil par défaut.
- **Interface chatbot classique** : bulles, réponses en streaming, conversations sauvegardées par
  profil (tiroir latéral : nouvelle, renommer, supprimer), indicateur d'outil en cours
  (`🔧 terminal…`), arrêt de la génération, régénération, raisonnement optionnel, rendu Markdown
  léger (titres, gras, code, blocs de code avec copie).
- **Envoi de fichiers** : bouton 📎 ou « Partager vers Hermes » depuis n'importe quelle appli.
  - Images → envoyées en `image_url` (data URL), redimensionnées/compressées automatiquement.
  - Fichiers texte / code / CSV / JSON… (≤ 60 Ko) → insérés dans le message.
  - Les autres formats binaires (PDF, docx…) sont refusés avec un message clair : l'API server de
    Hermes **n'accepte pas** les parties `file`/`input_file` (HTTP 400 `unsupported_content_type`).
- **Réception de fichiers** : images renvoyées par l'agent (`MEDIA:` converties en data URL par
  Hermes) affichées, enregistrables et partageables ; blocs de code enregistrables en fichier ;
  export / partage de la conversation en Markdown. Les fichiers sont enregistrés dans
  `Téléchargements/Hermes/`.
- **Connexion** :
  - *Local / direct* : LAN, ou VPN déjà actif sur le téléphone (appli WireGuard officielle, Tailscale…).
  - *WireGuard VPN intégré* : importez/collez le `.conf` du pair ; le tunnel (wireguard-go officiel)
    s'ouvre automatiquement à l'utilisation du profil. Icône 🔑 pour connecter/déconnecter.
- **Test de connexion** (`/health` puis `/v1/models` authentifié) depuis l'écran du profil.
- Clés API et configurations WireGuard **chiffrées** (AES-GCM, Android Keystore).

## Configuration côté serveur Hermes

Dans le `.env` / `config.yaml` de Hermes, activez la plateforme API server :

```bash
API_SERVER_KEY=une-cle-longue-et-aleatoire
API_SERVER_HOST=0.0.0.0     # par défaut 127.0.0.1 : inaccessible depuis le téléphone
API_SERVER_PORT=8642
```

Puis lancez la gateway (`hermes gateway`). Dans l'appli, URL = `http://<ip-du-serveur>:8642`.

Via WireGuard, utilisez l'IP du serveur dans le tunnel (ex. `http://10.8.0.1:8642`) et veillez à ce
que `AllowedIPs` du pair couvre cette adresse. Pour ne pas exposer le port sur le LAN, vous pouvez
lier `API_SERVER_HOST` à l'IP WireGuard du serveur.

> HTTP en clair est autorisé (LAN / tunnel déjà chiffré). Pour un accès via Internet sans VPN,
> placez Hermes derrière un reverse proxy HTTPS.

### Continuité de session

Par défaut, l'appli envoie l'historique local complet (comportement OpenAI standard). L'option
« Continuité de session côté serveur » envoie `X-Hermes-Session-Id` : Hermes reprend alors
l'historique depuis sa base de sessions et seul le dernier message est transmis.

## Installer l'APK

- **GitHub Actions** : chaque push compile l'APK (onglet *Actions* → dernier run → artefact
  `HermesConnector-apk`). Un tag `v*` crée une release avec les APK.
- Autoriser « Installer des applis inconnues » sur le téléphone, puis ouvrir l'APK.

> L'APK release est signé avec la clé de debug pour être installable directement. Pour une
> diffusion publique, configurez votre propre keystore dans `app/build.gradle.kts`.

## Compiler localement

Prérequis : JDK 17+ (21 recommandé), Android SDK avec `platforms;android-37.0` et
`build-tools;37.0.0`.

```bash
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew testDebugUnitTest assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```

Stack : Kotlin, Jetpack Compose (Material 3), OkHttp (SSE), kotlinx.serialization,
`com.wireguard.android:tunnel`, AGP 9.3 / Gradle 9.6.
