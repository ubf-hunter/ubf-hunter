# Suivi des finances personnelles (Android) — Document de conception

Statut : **validé par l'utilisateur, étape 1 implémentée** (voir `suivi-finances/`). Écart par rapport à ce document : le stockage local est un fichier JSON (même format que le fichier distant) et non Room, pour réduire le nombre de pièces non vérifiables hors CI ; le volume de données est faible.

## 1. But
Noter dépenses et revenus sur le téléphone, voir où part l'argent, et garder une copie des données dans un fichier JSON d'un dépôt GitHub privé. Tout fonctionne sans réseau ; la synchro se fait quand le réseau est là.

**Hors périmètre** : budgets, multi-comptes, récurrences, graphiques avancés, multi-devises, chiffrement, iPhone, Play Store.

## 2. Technologie (mon choix, à corriger si besoin)

| Option | Pour | Contre |
|---|---|---|
| **A. Kotlin + Jetpack Compose (natif)** — *recommandée* | Synchro en arrière-plan fiable (WorkManager : se déclenche au retour du réseau, même app fermée) ; stockage sécurisé du jeton via Android Keystore ; APK léger ; stockage local en fichier JSON (écriture atomique + copie de secours) | Je ne peux pas compiler l'UI Android dans ce conteneur (voir §9) |
| B. Flutter | Un seul code, jolie UI | Synchro app fermée via plugin tiers, moins fiable ; APK plus lourd |
| C. React Native / Capacitor (JS/TS) | Proche de ton profil JS/React | Tâches de fond et Keystore passent par des plugins ; plus de pièces fragiles |

**Choix : A.** Le point 7 (synchro même app fermée) et le point 9 (jeton sécurisé) sont des fonctions natives Android ; le natif est le chemin le plus direct. Android uniquement, donc pas besoin du multiplateforme.

Détails : Kotlin, Jetpack Compose (Material 3), WorkManager, kotlinx.serialization, `HttpURLConnection` (pas de dépendance réseau), minSdk 26 (Android 8).

## 3. Architecture
Trois couches. Le cœur est du Kotlin pur, sans Android, donc testable sur n'importe quelle machine.

- `core/` (module JVM pur) : modèles, **fusion**, lecture/écriture JSON, **moteur de synchro** (parle à une interface `RemoteStore`).
- `app/` (Android) : fichier d'état local, implémentation GitHub de `RemoteStore`, WorkManager, écrans Compose, stockage du jeton.
- `.github/workflows/` : tests + construction de l'APK + publication.

## 4. Modèle de données
Montants en **centimes entiers** (pas de virgule flottante). Devise : EUR, formatée à la française.

```json
{
  "version": 1,
  "currency": "EUR",
  "categories": [
    { "id": "c-uuid", "name": "Alimentation", "updatedAt": "2026-12-01T10:15:30.123Z", "deleted": false }
  ],
  "operations": [
    { "id": "o-uuid", "type": "expense", "amountCents": 1250, "date": "2026-12-01",
      "label": "Courses", "categoryId": "c-uuid", "note": "",
      "updatedAt": "2026-12-01T10:15:30.123Z", "deleted": false }
  ]
}
```

- `type` = `expense` | `income`, montant toujours positif.
- Identifiants : UUID générés sur l'appareil.
- Suppression = **tombstone** (`deleted: true`, on garde la ligne et on met à jour `updatedAt`), c'est ce qui permet de propager une suppression.
- Supprimer une catégorie utilisée : la catégorie est marquée supprimée, mais ses opérations gardent leur lien et s'affichent sous « Nom (supprimée) » ; rien n'est perdu.
- Le fichier est trié par `id` à l'écriture, pour des différences Git lisibles.
- `version` inconnue (plus récente que l'app) : l'app **refuse de synchroniser** et le dit, au lieu d'écraser.

## 5. Règles de fusion (par élément, opérations et catégories)
1. Union des identifiants local + distant.
2. Présent d'un seul côté : on le garde (tombstone compris).
3. Présent des deux côtés : celui dont `updatedAt` est le plus récent gagne.
4. Égalité exacte : le tombstone gagne, sinon départage déterministe (comparaison du contenu), pour que le résultat soit identique quelle que soit la direction de fusion.

Propriétés testées : idempotente, commutative, associative, aucune perte.
Limite connue : si les horloges de deux téléphones diffèrent beaucoup, « le plus récent » peut se tromper. Acceptable pour un seul utilisateur ; documenté.

## 6. Déroulement de la synchro
Fichier lu et écrit via l'API GitHub « Contents » (`GET`/`PUT /repos/{dépôt}/contents/{fichier}`), qui renvoie un `sha` ; l'écriture exige ce `sha` (verrou optimiste).

1. **Pull** : `GET`. 404 = fichier absent (première synchro). JSON illisible ou version inconnue = **erreur, on n'écrit rien**.
2. **Fusion** local ⊕ distant, sauvegarde du résultat en base locale.
3. **Push** : si le résultat diffère du distant, `PUT` avec le `sha`. Si rien n'a changé, aucune écriture (pas de commit inutile).
4. **Conflit** (409/422, quelqu'un a écrit entre-temps) : on recommence en 1, jusqu'à 3 fois.
5. Succès : `lastSyncAt` mis à jour, état = « Synchronisé ». Les modifications faites *pendant* la synchro restent marquées « en attente » et repartent au tour suivant.

Déclencheurs : après chaque modification (avec une courte temporisation), à l'ouverture de l'app, et au retour du réseau. Tout passe par une tâche WorkManager « uniquement si réseau », donc elle attend toute seule et survit à la fermeture de l'app. Un passage périodique (toutes les 12 h) sert de filet de sécurité. Une seule synchro à la fois.

États affichés : **Synchronisé** · **En attente** (modifs locales non envoyées / pas de réseau) · **Erreur** (jeton refusé, dépôt introuvable, fichier invalide…, avec un message clair).

## 7. Écrans (français)
1. **Mois** (accueil) : `‹ Décembre 2026 ›`, indicateur de synchro, carte résumé (dépenses, revenus, solde), répartition des dépenses par catégorie (montant + %), liste des opérations du mois (récentes d'abord), bouton **+**. Toucher une opération = la modifier ; glisser ou menu = supprimer (avec « Annuler »).
2. **Saisie / modification** : montant (clavier numérique, focus immédiat), bascule Dépense/Revenu (Dépense par défaut), date (aujourd'hui), libellé, catégories en pastilles, note facultative, **Enregistrer**.
3. **Catégories** : liste, ajouter, renommer, supprimer. Catégories de départ : Alimentation, Logement, Transport, Loisirs, Santé, Vêtements, Factures, Revenus, Autre.
4. **Réglages** : dépôt (`propriétaire/nom`), fichier, jeton (champ masqué ; une fois enregistré, jamais réaffiché, seulement « Remplacer »), « Tester la connexion », « Synchroniser maintenant », dernière synchro. *(Étape 2 : export/import JSON, avertissement des 7 jours.)*

## 8. Sécurité et confidentialité
- Jeton : **fine-grained token**, limité au seul dépôt de données, permission *Contents : lecture/écriture*. Chiffré avec une clé Android Keystore (AES-GCM), exclu des sauvegardes Android, jamais journalisé ni affiché.
- Seul hôte contacté : `api.github.com`. Aucune statistique, aucun service tiers.
- Fichier JSON non chiffré, dans un dépôt **privé** (conforme à la demande).

## 9. Livraison et contraintes de construction
- **Constat** : dans ce conteneur, le dépôt Maven de Google (`dl.google.com`) est bloqué ; je ne peux donc pas compiler l'application Android ici. Je peux en revanche compiler et tester le module `core` (fusion, JSON, synchro) si Maven Central est accessible (à vérifier).
- L'APK est construit par **GitHub Actions** ; les tests tournent à chaque push. Je lis les journaux de CI pour corriger. Risque assumé : la première compilation de l'UI peut demander quelques itérations.
- Téléchargement : **GitHub Release** avec `suivi-finances.apk` (lien direct, ouvrable depuis le téléphone). Installation : autoriser « sources inconnues » pour le navigateur.
- Signature : une clé de signature fixe est utilisée à chaque build, pour que chaque nouvelle version **s'installe par-dessus la précédente sans perdre les données**. (Clé de debug, non secrète, suffisante pour un usage personnel.)

## 10. Tests (priorité)
- **Fusion** : un seul côté, modif des deux côtés (le plus récent gagne), suppression vs modification (selon `updatedAt`), égalité, idempotence, commutativité, associativité, grandes listes aléatoires (aucune perte).
- **Synchro** (faux dépôt distant en mémoire, avec `sha`) : première synchro (404), pull-fusion-push, aucune écriture si rien n'a changé, conflit 409 puis nouvel essai, 3 échecs, hors-ligne (reste « en attente », rien perdu), jeton invalide, JSON corrompu ou version inconnue (**le fichier distant n'est jamais écrasé**), modification pendant la synchro.
- Tests unitaires du résumé mensuel (totaux, répartition, changement de mois).

## 11. Plan par étapes
1. **Étape 1 (points 1 à 9)** : cœur + tests, base locale, écrans, synchro, workflow CI + APK.
2. **Étape 2 (points 10 et 11)** : export/import JSON, avertissement « non synchronisé depuis 7 jours ».

## 12. Décisions à confirmer
1. **Où mettre le code de l'appli** ?
2. **Dépôt de données** (privé) et nom du fichier.
3. **Devise** : EUR.
