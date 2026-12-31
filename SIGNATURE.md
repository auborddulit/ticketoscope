# Signer Hannibal Lecteur avec ta clé

GitHub compile l'application. Pour qu'il la signe avec **ta** clé (ton fichier `.jks`), il faut lui donner la clé sous forme de **secrets**. Ce sont des valeurs chiffrées, rangées dans les réglages du dépôt. Elles ne sont jamais visibles dans le code, ni dans les journaux de compilation.

> ⚠️ Ne mets **jamais** le fichier `.jks` ni ses mots de passe dans le dépôt, dans un fichier du projet ou dans un message. Ils vont uniquement dans les secrets GitHub.

Pourquoi signer ? Android n'accepte une mise à jour que si elle est signée avec la même clé que la version installée. Avec ta clé, chaque nouvelle version s'installe par-dessus l'ancienne, sans rien désinstaller.

---

## 1. Retrouver l'alias de ta clé

Un fichier `.jks` peut contenir plusieurs clés, chacune avec un nom : l'**alias**. Dans un terminal :

```bash
keytool -list -keystore ~/monfichier.jks
```

(Remplace `monfichier.jks` par le vrai nom de ton fichier.)

Tape le mot de passe du fichier. Repère la ligne qui contient `PrivateKeyEntry` : le mot au début de cette ligne est l'alias. Par exemple, dans `ticketoscope, 8 déc. 2026, PrivateKeyEntry,`, l'alias est `ticketoscope`.

Si la commande `keytool` est introuvable, installe Java : `sudo apt install default-jre-headless` (Debian, Ubuntu) ou `sudo dnf install java-latest-openjdk-headless` (Fedora).

## 2. Transformer le fichier en texte

GitHub ne stocke que du texte. On convertit donc le fichier en base64 :

**Linux :**
```bash
base64 -w0 ~/monfichier.jks > ~/keystore.txt
```

**macOS :**
```bash
base64 -i ~/monfichier.jks -o ~/keystore.txt
```

## 3. Créer les 4 secrets sur GitHub

Sur la page du dépôt : **Settings → Secrets and variables → Actions → New repository secret**. Crée ces 4 secrets, en respectant exactement les noms :

| Nom du secret | Valeur |
|---|---|
| `KEYSTORE_BASE64` | tout le contenu de `keystore.txt` (une seule longue ligne) |
| `KEYSTORE_PASSWORD` | le mot de passe du fichier `.jks` |
| `KEY_ALIAS` | l'alias trouvé à l'étape 1 |
| `KEY_PASSWORD` | le mot de passe de la clé (souvent le même que celui du fichier) |

**Variante en ligne de commande**, si tu as l'outil `gh` (connecté avec `gh auth login`) :

```bash
gh secret set KEYSTORE_BASE64 -R auborddulit/ticketoscope < ~/keystore.txt
gh secret set KEYSTORE_PASSWORD -R auborddulit/ticketoscope
gh secret set KEY_ALIAS -R auborddulit/ticketoscope
gh secret set KEY_PASSWORD -R auborddulit/ticketoscope
```

Les trois dernières commandes te demandent la valeur au clavier, sans l'afficher.

## 4. Effacer le fichier texte

Le fichier `keystore.txt` contient ta clé en clair : supprime-le.

```bash
shred -u ~/keystore.txt   # Linux
rm -P ~/keystore.txt      # macOS
```

**Garde une sauvegarde de ton `.jks` et de ses mots de passe** (clé USB, gestionnaire de mots de passe…). Si tu les perds, plus aucune mise à jour ne pourra s'installer par-dessus : il faudra désinstaller l'app.

## 5. Relancer la compilation

Onglet **Actions → Compiler l'APK → Run workflow**. Dans le résumé de la compilation, tu dois voir « Clé de signature trouvée ». La page **Releases** indique alors « Version signée avec ta clé ».

## 6. Installer

Si tu avais installé une version de test (non signée avec ta clé), **désinstalle-la d'abord** : Android refuse une mise à jour signée avec une autre clé. Ensuite, toutes les versions suivantes s'installeront par-dessus.

---

### Vérifier la signature (facultatif)

Compare l'empreinte SHA-256 de ta clé avec celle de l'APK :

```bash
keytool -list -v -keystore ~/monfichier.jks -alias TON_ALIAS | grep SHA256
keytool -printcert -jarfile HannibalLecteur.apk | grep SHA256
```

Les deux empreintes doivent être identiques.

### En cas d'erreur

- **« Keystore was tampered with, or password was incorrect »** : le secret `KEYSTORE_PASSWORD` est faux.
- **« Cannot recover key »** : le secret `KEY_PASSWORD` est faux.
- **« No key with alias … found »** : le secret `KEY_ALIAS` est faux (attention aux majuscules).
- **Erreur de base64** : recrée `KEYSTORE_BASE64` en collant le contenu complet de `keystore.txt`, sans espace ni retour à la ligne.
