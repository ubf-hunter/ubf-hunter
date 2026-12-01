# Suivi finances (Android)

Application Android pour noter ses dépenses et ses revenus, voir où part l'argent, et garder une copie de ses données dans un fichier JSON d'un **dépôt GitHub privé**. Tout fonctionne sans réseau ; la synchronisation se fait dès que le réseau est disponible.

## Installer l'application

1. Sur le téléphone, ouvrir la page **Releases** du dépôt et télécharger `suivi-finances.apk` de la dernière version.
2. Ouvrir le fichier téléchargé. Android demande d'autoriser l'installation depuis cette source (le navigateur) : accepter.
3. Une nouvelle version s'installe **par-dessus** l'ancienne, sans perdre les données (la signature est la même à chaque version).

## Configurer la synchronisation (une seule fois)

1. Sur GitHub, créer un **dépôt privé** pour les données (par exemple `finances-data`). Il n'a pas besoin de contenu : le fichier sera créé à la première synchro.
2. Créer un **jeton d'accès fine-grained** (GitHub → Settings → Developer settings → Personal access tokens → Fine-grained tokens) :
   - *Repository access* : **Only select repositories** → uniquement le dépôt de données ;
   - *Permissions* → *Repository permissions* → **Contents : Read and write** ;
   - une durée d'expiration longue (la synchro s'arrête quand le jeton expire : l'appli affiche alors « Erreur »).
3. Dans l'application : **Réglages** (roue dentée) → saisir `proprietaire/nom-du-depot`, le nom du fichier (`finances.json`) et le jeton → **Tester la connexion** → **Enregistrer**.

Le jeton est chiffré avec une clé de l'Android Keystore, n'est jamais réaffiché, et exclu des sauvegardes. Le seul serveur contacté est `api.github.com`.

## Comment ça marche

- Les données sont d'abord enregistrées **sur le téléphone**, immédiatement.
- La synchro se lance après chaque modification, à l'ouverture de l'appli, au retour du réseau (même appli fermée, si Android l'autorise) et toutes les 12 h. Indicateur en haut de l'écran : *Synchronisé*, *En attente* ou *Erreur*.
- Chaque opération a un identifiant unique et une date de dernière modification. Si la même opération a été changée sur deux appareils, **la plus récente gagne** ; une suppression se propage aux autres appareils (elle est conservée dans le fichier sous forme de ligne marquée `deleted`).
- Si le fichier distant est illisible ou d'une version inconnue, **il n'est jamais écrasé** : l'appli affiche une erreur.

### Format du fichier

```json
{
  "version": 1,
  "currency": "EUR",
  "categories": [
    { "id": "cat-alimentation", "name": "Alimentation", "updatedAt": "1970-01-01T00:00:00Z", "deleted": false }
  ],
  "operations": [
    { "id": "…", "type": "expense", "amountCents": 1250, "date": "2026-12-01",
      "label": "Courses", "categoryId": "cat-alimentation", "note": "",
      "updatedAt": "2026-12-01T10:15:30.123Z", "deleted": false }
  ]
}
```

Montants en centimes entiers, `type` = `expense` ou `income`, dates `AAAA-MM-JJ`.

## Développement

```bash
cd suivi-finances
./gradlew :core:test          # tests de la fusion, de la synchro et du client GitHub (sans Android)
CI=true ./gradlew :app:assembleRelease   # APK (nécessite le SDK Android)
```

- `core/` : Kotlin pur (modèle, fusion, JSON, résumé du mois, dépôt local, moteur de synchro, client GitHub). Testé sans téléphone.
- `app/` : interface Jetpack Compose, tâches WorkManager, stockage sécurisé du jeton.
- `.github/workflows/suivi-finances.yml` : à chaque envoi, lance les tests, construit l'APK et le publie dans une Release.

**Signature** : la clé de signature (`app/suivi.keystore`) est volontairement dans le dépôt, avec un mot de passe public. Elle sert uniquement à garder la même signature d'une version à l'autre pour permettre la mise à jour ; elle ne protège rien. N'installe que des APK que tu as téléchargés depuis ta propre page Releases.

## À venir (étape 2)

Export / import manuel d'un fichier JSON de secours, et avertissement quand les données n'ont pas été synchronisées depuis 7 jours.
