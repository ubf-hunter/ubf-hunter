# Suivi des finances Android — Plan d'implémentation (étape 1 : points 1 à 9)

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans (exécution native, session unique). Cases `- [ ]` pour le suivi.

**Goal :** appli Android hors-ligne de suivi de dépenses/revenus, synchronisée avec un fichier JSON d'un dépôt GitHub privé, livrée en APK via GitHub Actions + Release.

**Architecture :** module `core` (Kotlin JVM pur : modèle, fusion, JSON, résumé, dépôt local, moteur de synchro, client GitHub en `HttpURLConnection`) testé localement ; module `app` (Compose, WorkManager, Keystore) compilé en CI. Le stockage local est **un fichier JSON** (même format que le fichier distant) et non Room : moins de pièces non vérifiables ici, volume de données faible. *Écart assumé par rapport au design (qui disait Room).*

**Tech Stack :** Kotlin 2.0.21, kotlinx.serialization 1.7.3, JUnit5/kotlin.test, Gradle 8.11.1, AGP 8.7.3, Compose BOM 2024.12.01, WorkManager 2.9.1, minSdk 26, compileSdk 35.

**Spec :** `docs/superpowers/specs/2026-12-01-suivi-finances-android-design.md`

## Global Constraints
- Dossier du projet : `suivi-finances/` (dépôt `ubf-hunter`, branche `ccr-203057ce-dwnlm9`) ; workflow dans `.github/workflows/suivi-finances.yml`.
- Montants en centimes entiers ; devise EUR ; interface 100 % en français.
- JSON : `version` = 1, `currency`, `categories[]`, `operations[]` ; suppression = tombstone (`deleted`).
- Seul hôte contacté : `api.github.com`. Jeton jamais affiché ni journalisé.
- Fusion : `updatedAt` le plus récent gagne ; égalité → tombstone gagne, sinon départage déterministe.
- Un fichier distant illisible ou de version inconnue n'est **jamais** écrasé.

## Review Focus
- Catégories par défaut créées sur deux appareils : identifiants **fixes** + date d'epoch, sinon doublons après synchro. (Task 4, 6)
- Modification faite pendant une synchro : reste « en attente ». (Task 4, 6)
- Fichier distant volumineux (> 1 Mo, contenu vide dans la réponse JSON) : relecture en mode brut. (Task 5)
- 404 ambigu (fichier absent vs dépôt/jeton incorrect). (Task 5)
- Suppression d'une catégorie utilisée : les opérations restent visibles. (Task 3)

## Fichiers (core, `suivi-finances/core/src/main/kotlin/fr/suivifinances/core/`)
`Model.kt` · `Codec.kt` · `Merge.kt` · `Summary.kt` · `Repository.kt` · `Sync.kt` · `GitHubRemoteStore.kt` — tests dans `src/test/kotlin/...` (un fichier par unité).

## Tasks
### Task 1 — Squelette Gradle + modèle + codec JSON
- Créer `settings.gradle.kts` (inclut `:core` ; `:app` seulement si `CI` ou `-PwithApp`), `core/build.gradle.kts`, wrapper 8.11.1, `.gitignore`.
- `Model.kt` : `Category(id, name, updatedAt: Instant, deleted)`, `Operation(id, type: OpType, amountCents: Long, date: LocalDate, label, categoryId: String?, note, updatedAt, deleted)`, `Document(version=1, currency="EUR", categories, operations)`.
- `Codec.kt` : `DocumentCodec.encode(Document): String` (trié par id, indenté) ; `decode(String): Document` lève `InvalidDocumentException` (JSON/dates/montant < 0) ou `UnsupportedVersionException` (version ≠ 1).
- Tests `CodecTest` : aller-retour identique ; tri par id ; JSON cassé → `InvalidDocumentException` ; `version: 2` → `UnsupportedVersionException` ; date `2026-13-45` → `InvalidDocumentException`.

### Task 2 — Fusion
- `Merge.kt` : `fun merge(a: Document, b: Document): Document`.
- Tests `MergeTest` : un seul côté ; plus récent gagne (les deux sens) ; suppression plus récente vs modification ; modification plus récente que suppression (ressuscite) ; égalité de dates → tombstone ; égalité totale → résultat identique dans les deux sens ; idempotence ; commutativité ; associativité ; test aléatoire (graine fixe, 200 tours) : aucun id perdu, aucune ligne dupliquée.

### Task 3 — Résumé du mois
- `Summary.kt` : `fun summarize(doc: Document, month: YearMonth): MonthSummary` (`expenseCents`, `incomeCents`, `balanceCents`, `byCategory: List<CategoryTotal(categoryId, name, totalCents, percent)>`, `operations`).
- Tests `SummaryTest` : totaux ; solde ; opérations supprimées exclues ; ordre récentes d'abord ; répartition triée décroissante ; catégorie supprimée affichée « Nom (supprimée) » ; catégorie inconnue/nulle → « Sans catégorie » ; mois sans opération → zéros.

### Task 4 — Dépôt local
- `Repository.kt` : `interface LocalStore { fun load(): StoredState?; fun save(state: StoredState) }`, `StoredState(document, dirty, lastSyncAt: Instant?, lastError: String?)` ; `class FinanceRepository(store, clock: () -> Instant, newId: () -> String)` avec `state()`, `addOperation`, `updateOperation`, `deleteOperation`, `addCategory`, `renameCategory`, `deleteCategory`, `addListener`, `status(): SyncStatus` (`SYNCED | PENDING | ERROR`), `applyMerged(...)`, `markSynced(pushed: Document)`, `recordError(msg)`.
- Catégories par défaut au premier lancement : ids fixes `cat-alimentation`…, `updatedAt` = epoch.
- Tests `RepositoryTest` : ajout/modif/suppression mettent `dirty` et `updatedAt` ; suppression = tombstone ; persistance au rechargement ; défauts créés une seule fois ; `markSynced` avec document modifié entre-temps → reste `PENDING`.

### Task 5 — Client GitHub
- `GitHubRemoteStore(baseUrl, repo, path, token) : RemoteStore` ; `RemoteStore { fun read(): RemoteFile?; fun write(content: String, sha: String?): String }` ; exceptions `RemoteNetworkException`, `RemoteAuthException`, `RemoteNotFoundException`, `RemoteConflictException`.
- Tests `GitHubRemoteStoreTest` contre un faux serveur HTTP local : lecture OK ; fichier absent (404 + dépôt existant) → `null` ; dépôt introuvable → `RemoteNotFoundException` ; 401 → Auth ; 403 limite de débit → Network ; écriture avec `sha` ; 409 et 422 → Conflict ; contenu vide + encodage `none` → relecture en brut ; en-têtes (`Authorization`, `User-Agent`) envoyés ; serveur injoignable → Network.

### Task 6 — Moteur de synchro
- `Sync.kt` : `class SyncEngine(repo, remote, maxAttempts = 3)` ; `fun sync(): SyncResult` (`Success(pushed)`, `Failure(kind, message)` ; `ErrorKind = NETWORK | AUTH | NOT_FOUND | INVALID_REMOTE | CONFLICT | OTHER`).
- Tests `SyncEngineTest` (faux dépôt distant en mémoire avec `sha`) : première synchro (absent) ; pull-fusion-push ; rien à pousser → aucune écriture ; conflit puis réussite ; 3 conflits → `CONFLICT` ; hors-ligne → reste `PENDING`, données intactes ; auth → `ERROR` ; JSON distant corrompu et version inconnue → `INVALID_REMOTE`, **distant inchangé** ; modification pendant la synchro → `PENDING` ; deux appareils avec catégories par défaut → pas de doublons ; suppression d'un appareil propagée à l'autre.

### Task 7 — Application Android (socle)
- `app/` : manifeste (INTERNET, ACCESS_NETWORK_STATE, `allowBackup=false`), `FinanceApp`, `FileLocalStore` (écriture atomique), `SecureSettings` (AES-GCM Keystore), `SyncWorker` (CoroutineWorker, contrainte réseau, `retry()` sur NETWORK/CONFLICT), `SyncScheduler` (unique work + périodique 12 h), signature fixe.

### Task 8 — Écrans Compose
- Mois, Saisie/modification, Catégories, Réglages (voir spec §7). Navigation par état simple (pas de navigation-compose).

### Task 9 — CI et publication
- Workflow : tests `core`, `assembleRelease`, artefact, GitHub Release `suivi-finances-v<run>` avec `suivi-finances.apk`.
- `suivi-finances/README.md` : installation, création du dépôt de données et du jeton.

## Auto-relecture
Spec §2–§10 couverts par les tasks 1–9 ; points 10 et 11 reportés (étape 2). Noms cohérents (`RemoteStore`, `SyncEngine`, `StoredState`, `SyncStatus`).
