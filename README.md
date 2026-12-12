# Hermes Connector (Android)

Application Android publique (cible **Android 17 / API 37**, compatible Android 8.0+) pour discuter
avec un serveur [Hermes Agent](https://github.com/NousResearch/hermes-agent), en réseau local, en
HTTPS, via Tailscale ou à travers un tunnel **WireGuard** intégré. Aucune adresse, aucun identifiant ni aucune clé
n'est intégré à l'application : tout est saisi par l'utilisateur et stocké chiffré sur l'appareil.

## Deux types de serveur

| | **Hermes Web** (recommandé) | **API OpenAI** |
|---|---|---|
| Point d'entrée | serveur web / dashboard Hermes (`/api/ws`) | API server de la gateway (`/v1/chat/completions`) |
| Authentification | identifiant + mot de passe Hermes (fournisseur `basic`) → cookie → ticket WebSocket à usage unique | `Authorization: Bearer API_SERVER_KEY` |
| Conversations | stockées **sur le serveur** (liste, reprise, renommage/suppression selon le contrat) | stockées sur le téléphone |
| Fichiers envoyés | **tous types** : images (`image.attach_bytes`), autres fichiers téléversés (`file.attach`, référence `@file:`) ; contrat canonical : images | images + fichiers texte uniquement |
| Approbations / questions | cartes interactives (approbation de commande, `clarify`) | non disponibles |
| Arrêt | `session.interrupt` côté serveur | coupe le flux |

### Hermes Web — protocole

Implémentation calquée sur le client partagé Hermes (`json-rpc-channel.ts`) :

1. `GET /api/status` (`auth_required`), `POST /auth/password-login` `{provider: "basic", …}`,
   `GET /api/auth/me` — cookies conservés dans un CookieJar **propre à chaque profil**.
2. `POST /api/auth/ws-ticket` puis ouverture immédiate de `wss://…/api/ws?ticket=…`
   (nouveau ticket à chaque connexion ; le ticket n'est jamais journalisé).
3. JSON-RPC 2.0 : notification `gateway.ready` → contrat **canonical** (`session_authority: true`)
   ou **legacy**, sans bascule silencieuse ; `client.capabilities {server_requests: true}` ;
   heartbeat `gateway.ping` si annoncé ; frames multiples séparées par des sauts de ligne.
4. Sessions : `session.list` / `session.create` (`source: "gui"` en canonical) / `session.resume`,
   `prompt.submit` (canonical : `submission_id` créé avant l'envoi), événements `message.*`,
   `tool.*`, `reasoning.delta`, `status.update`…
5. Coupure réseau : reconnexion avec un nouveau ticket puis `session.resume` pour resynchroniser
   le transcript. **Un envoi ambigu n'est jamais renvoyé automatiquement.**
6. Aucun sélecteur de profil serveur, modèle, outil, `yolo` ou clé LLM n'est transmis : ces
   réglages restent imposés côté serveur.

> ⚠️ Masquer des boutons ne restreint pas les droits d'un compte. Pour isoler plusieurs
> utilisateurs, déployez une instance Hermes isolée par personne (compte système/HOME ou conteneur
> séparé) et donnez à chacun son propre identifiant ; dans l'appli, un profil par instance.

## Fonctionnalités

- **Plusieurs profils** : chaque profil = un serveur Hermes (type, URL, identifiants ou clé API,
  mode de connexion). Changement de profil d'un tap depuis la barre du haut ; chaque profil a sa
  propre session (cookies non partagés).
- **Profils Hermes multiplexés** (type API OpenAI) : champ « Profil Hermes » → requêtes envoyées
  sur `/p/<profil>/…` (option `gateway.multiplex_profiles`). Vide = profil par défaut.
- **Interface chatbot classique** : bulles, réponses en streaming, conversations sauvegardées par
  profil (tiroir latéral : nouvelle, renommer, supprimer), indicateur d'outil en cours
  (`🔧 terminal…`), arrêt de la génération, régénération, raisonnement optionnel, rendu Markdown
  léger (titres, gras, code, blocs de code avec copie).
- **Envoi de fichiers** : bouton 📎 ou « Partager vers Hermes » depuis n'importe quelle appli.
  - Hermes Web : tout fichier jusqu'à 15 Mo est téléversé dans l'espace de la session.
  - API OpenAI : images (redimensionnées) et fichiers texte ≤ 60 Ko ; les autres formats sont
    refusés (l'API server rejette les parties `file`/`input_file`).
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

### Type « Hermes Web »

Prérequis : serveur web Hermes accessible en HTTPS (ou via le tunnel WireGuard), authentification
active avec le fournisseur `basic`, et Origin/Host correctement configurés pour l'adresse saisie dans
l'appli. Dans l'appli : adresse du serveur, identifiant et mot de passe Hermes, puis « Tester la
connexion » (indique le contrat détecté et le nombre de sessions visibles).

### Type « API OpenAI »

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

### Continuité de session (type API OpenAI)

Par défaut, l'appli envoie l'historique local complet (comportement OpenAI standard). L'option
« Continuité de session côté serveur » envoie `X-Hermes-Session-Id` : Hermes reprend alors
l'historique depuis sa base de sessions et seul le dernier message est transmis.

## Plusieurs agents sur un même serveur

Un serveur web Hermes peut héberger plusieurs agents (profils Hermes). Dans l'éditeur de profil
(type « Hermes Web »), renseignez adresse, identifiant et mot de passe puis touchez
**Récupérer les agents** : l'app lit `GET /api/profiles` et propose d'ajouter d'un coup les agents
cochés (un profil par agent, mêmes adresse / identifiants / mode de connexion). Le champ
**Agent** d'un profil peut aussi être saisi à la main ; vide = agent par défaut du serveur.

Chaque appel de session porte alors le champ `profile` (routage utilisé par Hermes Desktop) et
l'historique est lu comme dans Hermes Desktop : `GET /api/sessions` (agent du serveur) ou `GET /api/profiles/sessions` (agent nommé), triés par dernière activité, 100 max. Un serveur
lancé en mode isolé ne montre que l'agent de l'identifiant ; un agent inconnu répond `4064`.

## Inbox (comptes rendus des tâches planifiées)

Les tâches planifiées (cron) livrées dans l'Inbox apparaissent sous **Inbox** dans le panneau, pour
l'agent actif (`inbox.list` / `inbox.read`, état lu/non lu partagé avec Hermes Desktop). Chaque
compte rendu est une session : **Ouvrir le rapport** l'affiche, **En discuter** l'ouvre et place le
curseur dans la saisie ; le premier message en fait une discussion normale avec l'agent (une fois le
passage terminé — en lecture seule tant qu'il tourne). Rien n'est recopié dans un autre chat.
Un nouveau compte rendu terminé déclenche une notification. Sur un serveur sans Inbox, l'entrée
n'apparaît pas.

![Inbox](docs/apercu-inbox.png)

## Accès distant via Tailscale

Mode de connexion **Tailscale** (en plus de *Direct* et *WireGuard intégré*) : l'appli s'appuie sur
l'application Tailscale officielle, qui fournit le VPN vers le tailnet.

1. Sur le serveur de la maison : installer Tailscale, `tailscale up`, activer MagicDNS dans la console.
2. HTTPS conseillé : `tailscale serve --bg --https=443 https+insecure://localhost:<port_hermes>`
   publie le dashboard en `https://<machine>.<tailnet>.ts.net` avec un certificat valide.
3. Déclarer cette adresse comme `public_url` du dashboard Hermes (contrôle Origin/Host du WebSocket).
4. Dans l'appli : profil en mode **Tailscale**, adresse `https://<machine>.<tailnet>.ts.net`
   (ou `http://100.x.y.z:<port>` — le trafic reste chiffré par Tailscale).

L'appli vérifie que l'application Tailscale est installée et que le VPN est actif avant d'envoyer,
propose de l'ouvrir sinon, et reprend la session dès que le VPN revient. Une adresse LAN
(192.168.x.x) ne passe par Tailscale que si une machine de la maison l'annonce en *subnet router*.
Android n'autorise qu'un VPN à la fois : Tailscale et le tunnel WireGuard intégré s'excluent.
Android 17 classe 100.64.0.0/10 dans le « réseau local » : l'autorisation *Appareils à proximité*
peut donc être demandée pour une IP Tailscale.

## Interface

![Aperçu](docs/apercu.png)

Thème inspiré de la nouvelle interface Hermes Desktop (skin « Portal ») : canevas marine / gris clair,
bleu Hermes, polices Mona Sans et Oswald (licence SIL OFL, textes dans `app/src/main/assets/licenses`),
outils de l'agent repliés en une ligne dépliable, raisonnement en volet, compositeur en carte.

## État des tests

Tests unitaires JVM : client API OpenAI (SSE) et client Hermes Web contre un faux serveur
(login/cookie, ticket à usage unique, WebSocket, contrats legacy et canonical, pièces jointes,
approbations, reprise, reconnexion avec nouveau ticket). **Non testé** : appareil réel, serveur Hermes
réel, tunnel WireGuard, clarifications réelles, réseau dégradé.

## Installer l'APK

- **GitHub Actions** : chaque push compile l'APK (onglet *Actions* → dernier run → artefact
  `HermesConnector-apk`). Un tag `v*` crée une release avec les APK.
- Autoriser « Installer des applis inconnues » sur le téléphone, puis ouvrir l'APK.

### Signature

Les APK release sont signés avec une clé de signature qui n'est jamais dans le dépôt. Toujours
signer avec la même clé : Android refuse une mise à jour signée par une autre clé.

- **CI** : secrets du dépôt (*Settings → Secrets and variables → Actions*) `HERMES_KEYSTORE_BASE64`
  (le `.jks` encodé en base64), `HERMES_KEYSTORE_PASSWORD`, `HERMES_KEY_ALIAS`, `HERMES_KEY_PASSWORD`.
- **En local** : mêmes noms en variables d'environnement, ou un fichier `keystore.properties`
  à la racine (ignoré par git) avec `HERMES_KEYSTORE=<chemin du .jks>` et les trois autres.
- Sans clé, le build release est signé avec la clé de debug de la machine (avertissement dans le log).

## Compiler localement

Prérequis : JDK 17+ (21 recommandé), Android SDK avec `platforms;android-37.0` et
`build-tools;37.0.0`.

```bash
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew testDebugUnitTest assembleRelease
# → app/build/outputs/apk/release/HermesConnector-<version>-release.apk
```

Stack : Kotlin, Jetpack Compose (Material 3), OkHttp (SSE), kotlinx.serialization,
`com.wireguard.android:tunnel`, AGP 9.3 / Gradle 9.6.
