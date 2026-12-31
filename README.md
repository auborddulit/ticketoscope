<p align="center"><img src="icon.png" width="128" alt="Icône Hannibal Lecteur"></p>

# Hannibal Lecteur

*Le silence des portillons.* — *The silence of the gates.*

Anciennement Ticketoscope.

Petite application Android libre pour **lire le contenu d'une carte Navigo Easy** (et plus largement des cartes de transport Calypso / Intercode) avec le NFC du téléphone.

Elle affiche :

- **la carte** : réseau, date de fin de validité, numéro de série de la puce ;
- **les titres chargés** : contrats, dates, prix, compteurs ;
- **les derniers trajets** : date, heure, mode (métro, bus, RER…), opérateur, ligne, lieu ;
- **les données brutes** : tous les octets lus et les échanges avec la carte, à copier ou partager.

Elle garde la dernière lecture pour la revoir plus tard. Dans les **Réglages**, tu choisis le thème (Système, Clair ou Sombre), la couleur d'accent (celle du téléphone, à partir d'Android 12, ou une des six du kit) et, à partir d'Android 13, la langue (français ou anglais).

Son look suit le [kit graphisme](https://github.com/auborddulit/kit-graphisme-app) commun à mes apps (sous-module `kit-graphisme-app/`) ; les maquettes validées sont dans [`docs/maquettes/`](docs/maquettes/).

L'application est **en lecture seule** (elle n'écrit jamais sur la carte), n'a **pas accès à Internet** et ne demande que la permission NFC. Elle fonctionne sans services Google, donc parfaitement sur CalyxOS.

> Hannibal Lecteur est un projet indépendant, sans lien avec Île-de-France Mobilités, la RATP ou la SNCF. « Navigo » est une marque d'Île-de-France Mobilités.

---

## Installer l'application

GitHub compile l'application à chaque envoi de code (onglet **Actions**, 3 à 5 minutes), puis la publie dans **Releases**.

1. Sur le téléphone, ouvre la page du dépôt, puis **Releases** → la dernière version.
2. Touche `HannibalLecteur.apk` pour le télécharger.
3. Ouvre le fichier téléchargé. Android demande d'autoriser ton navigateur à installer des applications : accepte, puis **Installer**.
4. Active le NFC si besoin (l'app te propose un bouton), ouvre **Hannibal Lecteur** et pose ta carte **au dos du téléphone**, près de l'appareil photo, sans bouger pendant 1 à 2 secondes.

## Signature et mises à jour

Pour que les mises à jour s'installent par-dessus l'ancienne version, l'APK doit toujours être signé avec la même clé. GitHub signe avec **ta** clé si tu l'as enregistrée dans les secrets du dépôt : suis le guide [SIGNATURE.md](SIGNATURE.md).

Sans ces secrets, GitHub produit une version **de test**, signée avec une clé provisoire différente à chaque fois : il faut alors désinstaller l'ancienne version avant d'installer la nouvelle.

---

## Quelles cartes peut-on lire ?

Hannibal Lecteur ne lit que les cartes **Calypso** (norme ISO 14443-B, lue en `IsoDep`). Une carte Calypso d'un autre réseau est lue en brut ; le décodage (réseau, titres, validations) suit le format Intercode / EN 1545, et il n'est vérifié que sur Navigo Easy.

Légende : ✅ testé · 🟡 probable (Calypso, mais pas testé) · ❌ pas géré · ❓ pas vérifié.

### Cartes de transport en France

| Carte | Technologie | État |
|---|---|---|
| Navigo Easy, Navigo (Île-de-France) | Calypso / Intercode | ✅ Navigo Easy |
| Korrigo (Bretagne), OùRA (Rhône-Alpes), TaM (Montpellier), Envibus (Sophia-Antipolis), TransGironde | Calypso / Intercode | 🟡 |
| Strasbourg, SNCF (interopérabilité nationale) | Calypso | 🟡 |
| Autres réseaux (Lille, Toulouse…) | Inconnue | ❓ |

### Autres cartes à puce en France

| Carte | État |
|---|---|
| Carte Vitale | ❌ puce à contact, pas de NFC |
| Carte bancaire sans contact (EMV) | ❌ pas gérée, volontairement (données de paiement) |
| Carte d'identité (CNIe), passeport biométrique | ❌ autre protocole (ICAO 9303) ; voir l'appli France Identité |
| Badges et cartes Mifare Classic ou DESFire | ❌ le Classic demande des clés |

### Europe de l'Ouest

| Carte | Technologie | État |
|---|---|---|
| Mobib (Bruxelles) | Calypso | 🟡 |
| Lisboa Viva (Portugal) | Calypso | 🟡 |
| Venezia Unica, Carta Mobile de Pise (Italie) | Calypso | 🟡 |
| Oyster (Londres) | DESFire | ❌ données inaccessibles d'après Metrodroid |
| OV-chipkaart (Pays-Bas) | Mifare | ❌ demande des clés |

Ces listes viennent de [Metrodroid](https://github.com/metrodroid/metrodroid/wiki/Calypso), [FareBot](https://github.com/codebutler/farebot) et de la [Calypso Networks Association](https://calypsonet.org/?p=3968). Si tu lis une carte d'un autre réseau, [dis-le nous](#si-quelque-chose-ne-saffiche-pas-bien) : les données brutes permettent d'améliorer le décodage.

---

## Si quelque chose ne s'affiche pas bien

Le décodage des titres est le plus délicat : chaque type de titre a sa propre structure, et certaines ne sont pas encore décodées (l'app affiche alors « Structure XX pas encore décodée » avec les octets).

Touche **Copier toutes les données** et garde le texte : il contient tout ce qu'il faut pour améliorer le décodage.

---

## Organisation du code

| Fichier | Rôle |
|---|---|
| `app/src/main/java/fr/ticketoscope/MainActivity.kt` | Les écrans, et la détection de la carte en NFC |
| `app/src/main/java/fr/ticketoscope/CalypsoReader.kt` | Les commandes envoyées à la carte (SELECT, READ RECORD) et la sauvegarde de la dernière lecture |
| `app/src/main/java/fr/ticketoscope/En1545.kt` | Le décodage bit à bit et les structures Intercode |
| `app/src/main/java/fr/ticketoscope/CardSummary.kt` | La traduction des données en titres, trajets et infos de carte |
| `app/src/main/java/fr/ticketoscope/Theme.kt` | Le thème, les couleurs d'accent (kit graphisme), la langue et les réglages |
| `app/src/main/res/values/strings.xml`, `values-fr/` | Les textes, en anglais et en français |
| `app/src/main/java/fr/ticketoscope/Ui.kt`, `Illustration.kt` | Les briques de l'interface et les illustrations |
| `.github/workflows/build.yml` | La compilation et la signature automatiques sur GitHub |

Pour aller plus loin, le projet libre [Metrodroid](https://github.com/metrodroid/metrodroid) décode de nombreuses cartes de transport, avec les noms des stations.

---

## Icône

L'icône suit le style [Arcticons](https://github.com/Arcticons-Team/Arcticons) : traits blancs d'épaisseur constante sur une grille de 48 px, sans remplissage. Le fichier source est `branding/arcticons/hannibal_lecteur.svg`, prêt à être proposé au pack Arcticons. Sur Android, le même dessin est au trait encre sur fond bleu, et sert aussi d'icône monochrome pour les icônes à thème.

---

## Licence

Hannibal Lecteur est un logiciel libre, distribué sous **GNU General Public License v3.0 ou ultérieure**. Voir le fichier [LICENSE](LICENSE).

Tu peux l'utiliser, l'étudier, le modifier et le redistribuer ; toute version modifiée que tu distribues doit rester sous la même licence, avec son code source.
