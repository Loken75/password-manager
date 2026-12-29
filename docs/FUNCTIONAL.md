# Documentation fonctionnelle

## Table des matieres

1. [Presentation](#1-presentation)
2. [Installation et lancement](#2-installation-et-lancement)
3. [Premier demarrage](#3-premier-demarrage)
4. [Connexion](#4-connexion)
   - 4.1. [Dossier de travail (workspace)](#41-dossier-de-travail-workspace)
5. [Interface principale](#5-interface-principale)
6. [Types d'entrees](#6-types-dentrees)
   - 6.1. [Entrees mot de passe (Mots de passe)](#61-entrees-mot-de-passe-mots-de-passe)
   - 6.2. [Entrees application (Applications)](#62-entrees-application-applications)
   - 6.3. [Entrees cle SSH](#63-entrees-cle-ssh)
7. [Gestion des entrees](#7-gestion-des-entrees)
8. [Recherche, tri et filtres](#8-recherche-tri-et-filtres)
9. [Categories](#9-categories)
10. [Favoris](#10-favoris)
11. [Generateur de mots de passe](#11-generateur-de-mots-de-passe)
12. [Analyse de securite](#12-analyse-de-securite)
13. [Import et export](#13-import-et-export)
14. [Synchronisation distante](#14-synchronisation-distante)
15. [Parametres](#15-parametres)
16. [Changement du mot de passe maitre](#16-changement-du-mot-de-passe-maitre)
17. [Securite](#17-securite)
18. [Raccourcis clavier](#18-raccourcis-clavier)
19. [Verification des mises a jour](#19-verification-des-mises-a-jour)
20. [Service d'auto-remplissage (Android)](#20-service-dauto-remplissage-android)
21. [Structure des donnees utilisateur](#21-structure-des-donnees-utilisateur)
22. [Differences entre plateformes](#22-differences-entre-plateformes)

---

## 1. Presentation

Password Manager est une application multiplateforme permettant de stocker, organiser et securiser vos mots de passe dans un coffre-fort chiffre. Elle est disponible sur **desktop** (Windows, Linux, macOS) et **Android**, en francais et en anglais.

### Fonctionnalites principales

- Coffre-fort chiffre par utilisateur (AES-256-GCM)
- **Trois types d'entrees** : mots de passe, applications (codes PIN) et cles SSH
- Creation, modification, suppression et recherche d'entrees
- Generateur de mots de passe cryptographiquement sur
- Analyse de securite (mots de passe faibles, reutilises, anciens)
- Import/export unifie (CSV, JSON, sauvegarde chiffree) via une popup avec choix du format
- Synchronisation SFTP avec gestion des conflits (desktop et Android)
- Interface bilingue (francais / anglais)
- Themes systeme, clair et sombre
- Verrouillage automatique apres inactivite
- Effacement automatique du presse-papiers
- Desktop : distribution autonome avec JRE embarque (aucune installation Java requise)
- Android : application native Jetpack Compose / Material 3 (APK)

---

## 2. Installation et lancement

### 2.1. Desktop (Windows, Linux, macOS)

#### Prerequis (compilation)

- **Java (JDK) 21** ou superieur
- **Gradle 8.12** (wrapper inclus)

#### Compilation et lancement

```bash
./gradlew :desktop:fatJar
java -jar desktop/build/libs/password-manager.jar
```

Des scripts sont egalement fournis :

| Systeme | Script |
|---------|--------|
| Linux / macOS | `./scripts/run.sh` |
| Windows | `scripts\run.bat` |

Ces scripts utilisent automatiquement le JRE embarque s'il est present (`runtime/`), sinon le Java systeme.

#### Version autonome (avec JRE embarque)

La distribution autonome inclut un JRE minimal (~57 Mo). L'utilisateur final n'a pas besoin d'installer Java. Les archives sont disponibles sur la page [Releases](../../releases).

### 2.2. Android

#### Installation depuis la release

1. Telecharger l'APK depuis la page [Releases](../../releases)
2. Activer "Sources inconnues" dans les parametres Android (si necessaire)
3. Installer l'APK et lancer l'application

**Systemes supportes** : Android 8.0+ (API 26)

#### Compilation depuis les sources

Prerequis : Android SDK (API 35), JDK 17+

```bash
./gradlew :android:assembleDebug
# APK dans android/build/outputs/apk/debug/
```

---

## 3. Premier demarrage

Au premier lancement, aucun coffre n'existe. Vous devez en creer un :

1. Cliquez sur **Creer un coffre** (a droite du bouton Connexion)
2. Saisissez un nom d'utilisateur
   - Caracteres autorises : lettres, chiffres et underscores (`_`)
3. Choisissez un **mot de passe maitre** respectant les exigences :
   - Minimum **12 caracteres**
   - Au moins **1 majuscule** (A-Z)
   - Au moins **1 minuscule** (a-z)
   - Au moins **1 chiffre** (0-9)
   - Au moins **1 caractere special** (!@#$%...)
   - Ne doit pas etre un mot de passe courant (93 mots de passe connus rejetes, ex: "password", "letmein", "motdepasse")
4. Confirmez le mot de passe
5. Validez la creation

Une case a cocher **Afficher le mot de passe** permet de verifier la saisie lors de la creation.

> **Attention** : en cas d'oubli du mot de passe maitre, aucune recuperation n'est possible. Le chiffrement utilise (AES-256-GCM) rend les donnees definitivement inaccessibles sans ce mot de passe.

---

## 4. Connexion

L'ecran de connexion propose les actions suivantes :

| Action | Description |
|--------|-------------|
| Selectionner un utilisateur | Liste deroulante des utilisateurs existants |
| Saisir le mot de passe maitre | Champ masque, valider avec le bouton **Connexion** ou la touche **Entree** |
| Deverrouiller par empreinte (Android) | Bouton empreinte affiche si la biometrie est activee pour l'utilisateur. Se declenche automatiquement a la selection de l'utilisateur |
| Afficher / masquer le mot de passe | Case a cocher pour verifier la saisie |
| Choisir le dossier de travail | Selecteur du repertoire des coffres (voir [4.1](#41-dossier-de-travail-workspace)) |
| Creer un coffre | Bouton a droite du bouton **Connexion** |
| Changer la langue | Selecteur Francais / English en bas de l'ecran (effet immediat) |
| Mise a jour disponible | Detectee automatiquement a l'ouverture de l'ecran ; un dialog s'affiche et une icone reste accessible en haut a droite (voir [19](#19-verification-des-mises-a-jour)) |

### Protection anti brute-force

Apres **3 tentatives echouees consecutives** pour un meme utilisateur, le formulaire de connexion est temporairement desactive. Le delai augmente progressivement (jusqu'a 30 secondes) avant de pouvoir reessayer. Le compteur est reinitialise apres une connexion reussie. Ce compteur persiste meme apres un verrouillage/deverrouillage de l'application.

### 4.1. Dossier de travail (workspace)

L'application permet de choisir le **dossier ou sont lus et ecrits les coffres** (modele « workspace » a la Obsidian). Ce choix est **global et pre-connexion** : le selecteur de dossier figure sur l'ecran de connexion.

- **Desktop** : une liste deroulante des dossiers recents et un bouton `...` (selecteur de dossier). Au changement, l'application valide l'acces en ecriture, re-scanne les utilisateurs presents et propose de **deplacer** les coffres existants (`vault_*.enc`, `.bak`, `.sync_meta`, `.pending`) vers le nouvel emplacement. Le dossier courant peut aussi etre change via **Parametres > onglet General > Dossier de travail > Changer…** : l'operation deconnecte et renvoie a l'ecran de connexion (jamais de changement a chaud). Les huit derniers dossiers utilises sont memorises.
- **Android** : le dossier est choisi via le **Storage Access Framework (SAF)**. Le coffre devient alors visible dans les explorateurs de fichiers et **survit a la desinstallation** de l'application. Par defaut, le stockage interne de l'application est utilise. Si la permission sur le dossier choisi est revoquee, l'application retombe sur l'ecran de choix de dossier.

La confidentialite du coffre reste assuree par le chiffrement AES-256-GCM, y compris lorsque le coffre est place hors du bac a sable de l'application.

---

## 5. Interface principale

### Desktop

Apres connexion, l'interface desktop se compose de :

### 5.1. Barre de menus (fenetre)

| Menu | Sous-menus |
|------|-----------|
| **Fichier** | Importer..., Exporter..., --- , Deconnexion, Quitter |
| **Edition** | Changer le mot de passe maitre |
| **Outils** | Synchroniser maintenant (mode distant), Generateur de mots de passe |
| **Aide** | A propos |

### 5.2. Barre laterale de navigation

Une barre laterale gauche intitulee **NAVIGATION** liste les pages : **Mots de passe**, **Applications**, **Audit**, **Parametres** (la page active est surlignee). Les **cles SSH** et la **gestion des categories** sont des onglets de la page **Parametres**.

### 5.3. Page courante (liste + details)

Chaque page d'entrees (**Mots de passe**, **Applications**) presente en haut une barre de controle :

- une **barre de recherche** en temps reel ;
- une icone **tri** ouvrant un menu (sens croissant/decroissant + critere : titre, identifiant, email, site, categorie, force, date de creation, date de modification) ;
- une icone **filtres** revelant un panneau de **chips multi-selection** (favoris, categories, force, dates) — aucun chip selectionne = tout est affiche ;
- un bouton **"+ Nouvelle entree"**.

Sur la page **Mots de passe** s'ajoutent un **tableau de bord** (cartes **Entrees / Favoris / Securite** sur 20, calculees sur l'ensemble du coffre) et une rangee **"Recemment utilises"** (entrees recemment copiees ou modifiees).

La zone principale est une **liste de cartes** (favicon ou avatar, titre, sous-titre, badge de force pour les mots de passe, etoile favori) accompagnee d'un **panneau de details** a droite. La liste se parcourt a la souris ou **au clavier** (fleches Haut/Bas, Entree pour modifier ; anneau de focus visible). La **selection multiple** (Ctrl+clic, Maj+clic) fait apparaitre un menu **"Actions..."** en masse. Le panneau de details propose des boutons **Copier** (avec confirmation "Copie ✓") adaptes au type d'entree.

La page **Applications** suit la meme disposition (sans categorie ni force). Les **cles SSH** disposent de la meme liste + details, mais dans l'onglet **Parametres > Cles SSH**.

### 5.4. Barre de statut

Affiche en bas de la fenetre :
- L'état de la synchronisation, à droite : un clic ouvre ce qu'il y a à faire (voir 14.3)
- Le nom de l'utilisateur connecte
- Le nombre total d'entrees (mis a jour dynamiquement apres chaque ajout, modification, suppression ou import)

### Android

Apres connexion, l'interface Android se compose de quatre onglets en bas de l'ecran : **Coffre**, **Generateur**, **Audit** et **Reglages**. L'onglet Coffre comprend :

- **Barre de titre** : pastille de **synchronisation** si un serveur est configure (voir [14.6](#146-particularites-dandroid)) et **cadenas** pour verrouiller aussitot
- **Recherche** toujours visible, sur tout le coffre. Un second appui sur l'onglet Coffre y place le curseur
- **Puces** : Tout / Mots de passe / Applications, et Favoris
- **Bouton Trier et filtrer** : tri, categories, force et dates, dans une feuille qui s'applique en direct
- **Bandeau** quand un conflit ou une decision de synchronisation attend une reponse, ou hors ligne
- **Liste unique** des mots de passe et des applications : favicon, initiale ou telephone, titre, identifiant (ou e-mail s'il n'y a pas d'identifiant), mention « Faible », etoile, et **bouton de copie** du mot de passe ou du code. Sans recherche, filtre ni tri particulier, les favoris sont regroupes en tete
- **Selection multiple** : appui long (ou action TalkBack « Selectionner »), puis favoris, categorie pour les mots de passe, suppression avec confirmation. Seules les entrees affichees restent selectionnees
- **Bouton +** pour creer une entree

Les cles SSH se gerent dans les reglages. L'import et l'export aussi.

La navigation suit le pattern Android standard : appui sur le bouton retour pour revenir a l'ecran precedent.

---

## 6. Types d'entrees

Le coffre-fort gere trois types d'entrees. Les mots de passe et applications sont des pages de navigation ; les cles SSH sont gerees dans un onglet de la page Parametres (desktop : barre laterale de navigation + onglet Parametres > Cles SSH, Android : une liste commune pour mots de passe et applications, ecran dedie pour les cles SSH).

### 6.1. Entrees mot de passe (Mots de passe)

Type principal pour stocker les identifiants de connexion aux sites et services en ligne.

| Champ | Obligatoire | Description |
|-------|:-----------:|-------------|
| Titre | Oui | Nom du service ou du site |
| Identifiant | Non | Nom d'utilisateur |
| Email | Non | Adresse email |
| Mot de passe | Oui | Mot de passe du compte |
| URL du site | Non | Adresse web du service (cliquable dans le detail) |
| Notes | Non | Informations complementaires |
| Categorie | Non | Categorie de classement (liste deroulante) |
| Tags | Non | Etiquettes separees par des virgules |

Le formulaire affiche en temps reel un **indicateur de force** du mot de passe (barre coloree + texte). Une case a cocher **Afficher** permet de reveler le mot de passe saisi. Un bouton **Generer** permet d'ouvrir le generateur integre et d'inserer directement le mot de passe genere dans le champ.

Les entrees mot de passe sont les seules a supporter les **categories** et les **tags**.

### 6.2. Entrees application (Applications)

Type dedie au stockage des codes PIN et identifiants d'applications (banque, digicode, etc.).

| Champ | Obligatoire | Description |
|-------|:-----------:|-------------|
| Titre | Oui | Nom de l'application ou du service |
| Identifiant | Non | Nom d'utilisateur |
| Code PIN | Oui | Code PIN de l'application (masque par defaut) |
| Notes | Non | Informations complementaires |

Le champ **Code PIN** est masque par defaut avec un bouton **Afficher/Masquer**. Un bouton **Generer** permet de generer un code PIN numerique aleatoire de 4 a 6 chiffres (desktop et Android).

Les entrees application ne supportent ni les categories, ni les tags.

### 6.3. Entrees cle SSH

Type dedie au stockage des cles SSH pour l'authentification serveur.

| Champ | Obligatoire | Description |
|-------|:-----------:|-------------|
| Titre | Oui | Nom descriptif de la cle |
| Cle privee | Oui | Contenu de la cle privee (char[], copie defensive, effacement securise) |
| Cle publique | Non | Contenu de la cle publique |
| Type de cle | Non | Type de cle (RSA, Ed25519, etc.) |
| Empreinte | Non | Fingerprint de la cle |
| Notes | Non | Informations complementaires |

**Acces** : Parametres > Cles SSH (desktop) | Reglages > Cles SSH (Android)

Sur desktop, les cles SSH sont gerees dans un onglet de la page Parametres (`CoffreSshPanel`) avec liste de cartes, panneau de details et formulaire d'edition : on peut **creer, modifier, supprimer et marquer en favori**. Sur Android, elles sont gerees dans un ecran dedie accessible depuis les parametres (`SshKeyManagementScreen`) : on peut **creer (generation/import), consulter et supprimer** — l'edition et les favoris ne sont pas disponibles pour les cles SSH sur Android.

Les cles SSH ne supportent ni les categories, ni les tags. Elles supportent les **favoris** (etoile, tri prioritaire, operations en masse). Elles sont incluses dans les exports JSON et les sauvegardes chiffrees (.enc), mais pas dans les exports CSV. L'import JSON et l'import .enc incluent les cles SSH.

Sur desktop, les cles SSH se trouvent dans l'onglet Parametres > Cles SSH (`CoffreSshPanel`) : generation de cles (ED25519, RSA via JSch), import de fichiers PEM, et **"+ Nouvelle cle"** (creation manuelle, equivalent du "+ Nouvelle entree"). Sur Android, elles sont gerees dans un ecran dedie accessible depuis les parametres.

---

## 7. Gestion des entrees

Les operations de creation, modification et suppression s'appliquent a tous les types d'entrees. Le formulaire affiche est adapte automatiquement au type de l'onglet actif.

### 7.1. Creer une entree

**Acces** : Bouton **"+ Nouvelle entree"** (en haut de la page) | `Ctrl+N` | FAB (Android)

Le raccourci `Ctrl+N` cree une entree du type correspondant a l'onglet actuellement actif :
- Sur l'onglet **Mots de passe** : cree une entree mot de passe
- Sur l'onglet **Applications** : cree une entree application

Sur Android, le type se choisit en haut du formulaire tant que l'entree n'est pas enregistree. Il est propose d'apres la puce active.

Le formulaire affiche les champs specifiques au type d'entree (voir [section 6](#6-types-dentrees)).

### 7.2. Modifier une entree

- **Double-clic** sur la carte dans la liste
- Ou bouton **Modifier** du panneau de details / `Entree` sur la carte focalisee
- Ou **clic droit** > Modifier (menu contextuel)

Le formulaire de modification est identique a celui de creation, pre-rempli avec les valeurs existantes. Le type d'entree ne peut pas etre change apres creation.

Sur Android, la modification s'ouvre par le crayon de la fiche. Quitter une saisie modifiee, par la fleche ou le bouton retour, demande confirmation.

### 7.3. Supprimer une entree

**Acces** : Touche `Suppr` | Bouton **Supprimer** du panneau de details | Clic droit > Supprimer

Une boite de confirmation est affichee avant la suppression. L'action est irreversible. Si plusieurs entrees sont selectionnees, la confirmation indique le nombre d'entrees concernees. La suppression fonctionne sur tous les types d'entrees.

### 7.4. Selection multiple et operations en masse (Desktop)

La liste des entrees supporte la selection multiple (Ctrl+clic, Maj+clic). Des qu'au moins deux entrees sont selectionnees, le panneau de details laisse place a un menu **"Actions..."** en masse proposant les operations suivantes :

| Action | Description | Types concernes |
|--------|-------------|-----------------|
| **Supprimer la selection** | Supprime les entrees selectionnees apres confirmation | Tous |
| **Changer la categorie** | Reassigne toutes les entrees selectionnees a la categorie choisie | Mots de passe uniquement |
| **Ajouter aux favoris** | Marque toutes les entrees selectionnees comme favorites | Tous |
| **Retirer des favoris** | Retire le statut favori des entrees selectionnees | Tous |

### 7.5. Menu contextuel (Desktop - clic droit)

Un clic droit sur une carte de la liste affiche un menu contextuel avec les actions disponibles. Les options affichees s'adaptent au type d'entree :

| Action | Disponibilite | Description |
|--------|:------------:|-------------|
| Modifier | 1 entree | Ouvre le formulaire d'edition |
| Supprimer | 1+ entrees | Supprime avec confirmation |
| Copier le mot de passe | 1 entree (mot de passe) | Copie dans le presse-papiers |
| Copier l'identifiant | 1 entree (mot de passe, application) | Copie dans le presse-papiers |
| Copier l'email | 1 entree (mot de passe) | Copie dans le presse-papiers |
| Copier l'URL | 1 entree (mot de passe) | Copie dans le presse-papiers |
| Ouvrir l'URL | 1 entree (mot de passe) | Ouvre l'URL dans le navigateur par defaut |
| Copier le PIN | 1 entree (application) | Copie dans le presse-papiers |
| Dupliquer | 1 entree | Cree une copie de l'entree avec le prefixe "Copie de" |

### 7.6. Dupliquer une entree

**Acces** : Clic droit > Dupliquer (desktop) | Fiche > menu > Dupliquer (Android)

Cree une nouvelle entree identique a l'entree selectionnee avec le titre prefixe par "Copie de". Tous les champs specifiques au type sont copies. Disponible pour les entrees **mot de passe** et **application** (desktop et Android). Les cles SSH ne sont pas dupliquables.

### 7.7. Consulter les details

Cliquer sur une entree dans le tableau affiche ses details dans le panneau droit. Les champs affiches dependent du type d'entree :

**Entree mot de passe** :
- Titre (en gras, centre)
- Grille de details : identifiant, email, mot de passe, URL (cliquable — ouvre le navigateur), categorie, notes, dates de creation et modification
- **Mot de passe masque** par defaut (case a cocher **Afficher le mot de passe** pour le reveler)
- Le mot de passe se re-masque automatiquement apres **30 secondes**
- Bouton **Copier l'identifiant** pour copier le nom d'utilisateur dans le presse-papiers
- Bouton **Copier le mot de passe** pour copier le mot de passe dans le presse-papiers

**Entree application** :
- Titre (en gras, centre)
- Grille de details : identifiant, code PIN (masque), notes, dates de creation et modification
- **Code PIN masque** par defaut avec bouton d'affichage (re-masquage automatique apres 30 secondes)
- Bouton **Copier le PIN** pour copier le code PIN dans le presse-papiers

**Android** : la fiche commence par le mot de passe ou le code, masque. Les boutons de copie du secret et de l'identifiant (ou de l'e-mail) sont fixes en bas de l'ecran. Chaque autre champ rempli a son propre bouton de copie. Un site web s'ouvre depuis son champ ou depuis le menu.

---

## 8. Recherche, tri et filtres

### 8.1. Recherche en temps reel

La barre de recherche en haut de la page filtre les entrees au fur et a mesure de la saisie. Elle est insensible a la casse (raccourci `Ctrl+F` pour y placer le focus). Le perimetre de recherche depend du type d'entree (page active) :

| Type d'entree | Champs recherches |
|---------------|-------------------|
| **Mots de passe** | Titre, identifiant, email, URL, notes, categorie, tags |
| **Applications** | Titre, identifiant, notes |

Sur Android, la recherche porte sur les deux types a la fois, sans tenir compte des accents.

### 8.2. Tri

**Acces** : icone **tri** en haut de la page (desktop) | bouton **Trier et filtrer** (Android). Le menu propose un **basculeur de sens** (croissant / decroissant) puis le critere.

Les criteres disponibles dependent du type d'entree :

**Entrees mot de passe** (8 criteres) :

| Option | Comportement |
|--------|-------------|
| Titre | Ordre alphabetique sur le titre |
| Identifiant | Ordre alphabetique sur l'identifiant |
| Email | Ordre alphabetique sur l'email |
| Site (URL) | Ordre alphabetique sur l'URL |
| Categorie | Regroupement alphabetique par categorie |
| Force | Tri par force du mot de passe (Faible, Moyen, Fort, Tres fort) |
| Date de creation | Plus recemment cree en premier |
| Date de modification | Plus recemment modifie en premier |

**Entrees application** : Titre, Identifiant, Date de creation, Date de modification.

Le tri par date est ainsi scinde en **date de creation** et **date de modification** sur les deux clients. Sur **Android**, les **favoris restent toujours regroupes en premier** quel que soit le critere et le sens (tri en deux blocs : favoris, puis le reste).

### 8.3. Filtres de securite

Les mots de passe **faibles** sont isolables via le chip de filtre **Force > Faible**. Les mots de passe **faibles, reutilises, anciens et compromis (HIBP)** sont detailles dans la page **Audit**. Ces analyses concernent uniquement les entrees mot de passe.

### 8.4. Filtrage par categorie

Le filtre par categorie (**chips de filtres**, sur desktop comme sur Android) s'applique uniquement aux entrees mot de passe ; il n'est pas affiche sur la page Applications (desktop) ni quand seules les applications sont listees (Android). La categorie (comme la force) est **multi-selectionnable** : plusieurs categories peuvent etre cochees simultanement ; aucune cochee = toutes les categories affichees.

### 8.5. Actualiser

**Acces** : `F5`

Recharge l'affichage du coffre depuis les donnees en memoire.

---

## 9. Categories

Les categories s'appliquent exclusivement aux **entrees mot de passe**. Les entrees application ne supportent pas les categories.

### Categories par defaut

| Categorie |
|-----------|
| Email |
| Bancaire |
| Reseaux sociaux |
| Travail |
| Autre |

Les noms des categories par defaut sont localises selon la langue de l'interface.

### Actions

| Action | Desktop | Android |
|--------|---------|---------|
| Voir toutes les entrees | Cliquer sur **Toutes les categories** dans le panneau gauche | Trier et filtrer > aucune categorie cochee |
| Filtrer par categorie | Cliquer sur une categorie dans le panneau gauche | Trier et filtrer > une ou plusieurs categories |
| Ajouter une categorie | Bouton **Ajouter une categorie** en bas du panneau gauche | Reglages > Gerer les categories > champ d'ajout |
| Supprimer une categorie | Bouton **Supprimer la categorie** (panneau gauche) | Reglages > Gerer les categories > icone supprimer |

Les categories personnalisees sont sauvegardees dans le coffre et persistent entre les sessions.

### Gestion des categories (Android)

**Acces** : Reglages > Gerer les categories

Cet ecran permet de :
- **Ajouter** une nouvelle categorie (max 50 caracteres, pas de doublons)
- **Supprimer** une categorie existante (confirmation requise)

Lors de la suppression d'une categorie, toutes les entrees qui lui etaient assignees sont automatiquement reassignees sans categorie.

Les categories creees dans le formulaire d'edition d'entree (en saisissant un nouveau nom dans le champ categorie) sont automatiquement ajoutees a la liste des categories du coffre.

---

## 10. Favoris

Les favoris fonctionnent pour les deux types d'entrees (mots de passe et applications).

### Marquer une entree comme favorite

- **Desktop** : clic droit sur la carte > **Basculer favori** (ou en masse via le menu **Actions...**)
- **Android** : etoile de la fiche ou de la saisie, selection multiple, ou action TalkBack sur la ligne

### Tri par favoris

Les entrees favorites apparaissent automatiquement **en premier** dans la liste, quel que soit le critere de tri selectionne (et, sur Android, quel que soit le sens croissant/decroissant).

### Filtrage par favoris

- **Desktop** : case a cocher "Favoris uniquement" dans la barre de filtres avances
- **Android** : puce **Favoris** au-dessus de la liste

### Operations en masse

- **Desktop** : selectionner plusieurs entrees puis menu "Actions..." > "Basculer favoris"
- **Android** : selection multiple (appui long) puis « Ajouter aux favoris » ou « Retirer des favoris »

### Persistance

Le statut favori est sauvegarde dans le coffre et exporte/importe via les formats CSV (colonne `favorite`) et JSON.

---

## 11. Generateur de mots de passe

**Acces** : Outils > Generateur de mots de passe | Bouton **Generer** dans le formulaire d'entree

### Options de generation

| Option | Description | Valeur par defaut |
|--------|-------------|:-----------------:|
| Longueur | Nombre de caracteres (8 a 128) | 16 |
| Majuscules (A-Z) | Inclure des lettres majuscules | Active |
| Minuscules (a-z) | Inclure des lettres minuscules | Active |
| Chiffres (0-9) | Inclure des chiffres | Active |
| Caracteres speciaux | Inclure `!@#$%^&*()-_=+[]{}|;:',.<>?/` | Active |
| Exclure caracteres ambigus | Retirer 0/O, 1/l/I | Desactive |

Le generateur garantit qu'au moins un caractere de chaque type active est present dans le mot de passe.

### Boutons d'action

| Bouton | Action |
|--------|--------|
| **Generer** | Cree un nouveau mot de passe |
| **Copier** | Copie le mot de passe dans le presse-papiers (efface automatiquement apres le delai configure) |
| **Utiliser** | Insere le mot de passe dans le champ du formulaire (disponible quand ouvert depuis un formulaire) |

Un indicateur de force du mot de passe est affiche en temps reel.

Sur Android, le generateur est un onglet, et s'ouvre aussi depuis une saisie. La longueur se regle au curseur, avec les boutons plus et moins, ou par des valeurs courantes (12, 16, 20, 32, 64).

---

## 12. Analyse de securite

**Acces** : page **Audit** — barre laterale de navigation (desktop) | barre de navigation du bas (Android)

L'analyse de securite s'applique exclusivement aux **entrees mot de passe**. Les entrees application ne sont pas evaluees par l'audit.

L'analyse examine les entrees mot de passe du coffre et genere une page visuelle. **Desktop et Android partagent desormais la meme organisation** en sections thematiques :
- **Vue d'ensemble** : cartes **Score** (/20, identique a la carte « Securite » du tableau de bord), **A corriger** (total des problemes) et **Forts**.
- **A risque** : callouts repliables **Faibles**, **Reutilises**, **Anciens (> N jours)**, **Compromis (HIBP)** — chacun depliant la liste des entrees concernees.
- **Points forts** : liste des **mots de passe forts** + **% de mots de passe uniques**.
- **Composition** : **Categories** (nombre distinct utilise), **Favoris**.
- **Completude** : entrees **sans URL**, **sans email**.
- **Activite** : **Ajoutes (30 j)**, **Modifies (30 j)**, **Plus ancien** (age du plus vieux mot de passe).

Sur Android, la page commence par le nombre de mots de passe **a revoir** (chacun compte une fois, meme s'il cumule plusieurs defauts) et le score. Vient ensuite « A corriger d'abord » : fuites connues s'il y en a, faibles, reutilises, anciens.

### 12.1. Mots de passe faibles

Liste les entrees dont le mot de passe est evalue comme **Faible** selon les criteres :
- Longueur insuffisante (< 8 caracteres)
- Diversite de caracteres insuffisante
- Sequences repetitives ou sequentielles

### 12.2. Mots de passe reutilises

Identifie les groupes d'entrees partageant un meme mot de passe. La reutilisation est un risque majeur : si un service est compromis, tous les comptes partageant ce mot de passe deviennent vulnerables.

### 12.3. Mots de passe anciens

Liste les entrees dont le mot de passe n'a pas ete modifie depuis plus de **180 jours** (configurable via les parametres du coffre).

### 12.4. Mots de passe compromis (HIBP)

Verifie si vos mots de passe apparaissent dans des fuites de donnees connues via l'API **Have I Been Pwned** (HIBP).

- **Declenchement manuel** : bouton "Verifier maintenant" dans la section HIBP de la page d'audit (necessite une connexion internet). Sur les deux clients, cette section est un **callout repliable** comme les autres ; appuyer sur "Verifier" lance l'analyse et deplie la section pour afficher la progression et les resultats
- **Confidentialite preservee** : seuls les 5 premiers caracteres du hash SHA-1 sont envoyes a l'API (modele k-Anonymity)
- **Resultat** : nombre de fois que le mot de passe a ete retrouve dans des fuites (0 = sur, >0 = compromis)
- **Gestion memoire** : le hash est manipule en `char[]` et efface apres utilisation
- **Erreurs** : en cas de timeout ou d'erreur reseau, le statut affiche "erreur" sans bloquer l'audit

### Indicateur de force

| Niveau | Couleur | Signification |
|--------|---------|---------------|
| Faible | Rouge | Mot de passe facilement devinable |
| Moyen | Orange | Protection minimale |
| Fort | Vert | Bonne securite |
| Tres fort | Bleu | Securite optimale |

Le resultat affiche le nombre total de problemes detectes, ou confirme qu'aucun probleme n'a ete trouve.

---

## 13. Import et export

L'import et l'export se font via une **popup unifiee** (desktop et Android) qui propose le choix du format : CSV, JSON ou sauvegarde chiffree (.enc). Les trois types d'entrees sont pris en charge (mots de passe et applications en CSV/JSON/.enc ; cles SSH en JSON et .enc uniquement).

**Acces** : Fichier > Importer... / Exporter... (desktop) | Reglages > Coffre > Importer... / Exporter... (Android)

### 13.1. Import CSV

Selectionnez un fichier CSV (taille max : 10 Mo). L'import detecte automatiquement :

- **Le separateur** : virgule (`,`) ou point-virgule (`;`)
- **Les colonnes** : reconnaissance multilingue des en-tetes
- **Le type d'entree** : via la colonne `type`

#### Colonne type

La colonne `type` determine le type d'entree a creer :

| Valeur | Type d'entree |
|--------|---------------|
| `PASSWORD` (ou absent) | Entree mot de passe |
| `APP` | Entree application |

**Retrocompatibilite** : si la colonne `type` est absente, toutes les entrees sont importees comme des entrees mot de passe (comportement identique aux versions precedentes).

#### Noms de colonnes reconnus

**Champs communs et entrees mot de passe** :

| Champ | Alias acceptes |
|-------|---------------|
| Titre | `title`, `organisme`, `name`, `nom`, `titre` |
| Type | `type`, `entry_type` |
| Identifiant | `username`, `identifiant`, `login`, `adresse mail / identifiant` |
| Email | `email`, `mail`, `adresse mail`, `e-mail`, `courriel` |
| Mot de passe | `password`, `mdp`, `mot de passe`, `pass` |
| URL | `url`, `site`, `website`, `lien` |
| Notes | `notes`, `description`, `commentaire` |
| Categorie | `category`, `categorie` |
| Tags | `tags`, `etiquettes` |
| Favori | `favorite`, `favori`, `starred` |

**Champs entrees application** :

| Champ | Alias acceptes |
|-------|---------------|
| Code PIN | `pin`, `code pin`, `app_pin` |

La detection est insensible a la casse et aux accents.

> **Note** : une colonne `pseudo` / `nickname` / `alias` / `surnom` / `display name` est reconnue a l'import et mappee sur l'**identifiant** (si celui-ci n'est pas deja fourni par une autre colonne). Il n'existe pas de champ « pseudo » distinct dans les entrees.

#### Repli positionnel

Si aucun en-tete n'est reconnu, les colonnes sont interpretees dans l'ordre : titre, identifiant, mot de passe, URL, notes, categorie, tags (compatibilite avec les fichiers existants, import en tant qu'entrees mot de passe).

#### Limites

- Maximum **10 000 entrees** par import
- Maximum **10 000 caracteres** par champ
- Les caracteres de controle (sauf tabulation et retour a la ligne) sont automatiquement supprimes
- Categorie par defaut si vide : "Autre" (entrees mot de passe uniquement)
- Tags separes par des points-virgules dans le CSV

#### Exemples de formats supportes

Format standard avec virgule (entrees mot de passe) :
```csv
type,title,username,email,password,url,notes,category,tags
PASSWORD,Gmail,john_doe,john@example.com,MyP@ssw0rd,https://gmail.com,Compte principal,Email,google;mail
```

Format avec entrees mixtes :
```csv
type,title,username,pin,password,email,url,notes,category,tags
PASSWORD,Gmail,john_doe,,MyP@ssw0rd,john@example.com,https://gmail.com,Compte principal,Email,google;mail
APP,Banque Mobile,user123,1234,,,,,,
```

Format francais avec point-virgule (retrocompatible, pas de colonne type) :
```csv
Organisme;URL;Adresse mail / Identifiant;Mdp;Description
Gmail;https://gmail.com;user@example.com;MyP@ssw0rd;Compte principal
```

### 13.2. Import JSON

Importe un fichier JSON au format d'export de l'application. Le format JSON supporte automatiquement les trois types d'entrees via des listes separees (`entries`, `appEntries`, `sshKeyEntries`). Chaque entree recoit un nouvel identifiant unique. Les champs sont assainis et tronques a 10 000 caracteres.

### 13.3. Import sauvegarde chiffree

Importe les entrees depuis un fichier coffre chiffre (`.enc`) provenant d'un autre utilisateur ou d'une sauvegarde. Un champ de mot de passe (masque par defaut, avec case a cocher **Afficher**) permet de saisir le mot de passe maitre du vault source. Les entrees dechiffrees (mots de passe, applications et cles SSH) sont **ajoutees par fusion** au coffre courant (les entrees existantes ne sont pas ecrasees).

Sur les deux clients, une entree deja presente a l'identique est ignoree ; si son contenu differe, la version importee est ajoutee a cote. Une entree supprimee du coffre courant est restauree. Les entrees ajoutees prennent la date du jour, pour etre envoyees aux autres appareils. Les suppressions enregistrees dans le fichier source ne sont pas importees.

### 13.4. Export CSV

Exporte les entrees mots de passe et applications avec une colonne `type` indiquant le type d'entree (`PASSWORD`, `APP`). Les colonnes exportees sont : `type`, `title`, `username`, `email`, `password`, `url`, `notes`, `category`, `tags`, `favorite`, `pin`. Les champs non applicables a un type donne sont laisses vides. Les cles SSH ne sont pas incluses dans l'export CSV (utiliser JSON ou .enc).

> **Avertissement** : les donnees exportees ne sont **pas chiffrees**. Un message d'avertissement est affiche avant l'export.

> **Protection anti-injection** : les champs commencant par `=`, `+`, `-`, `@`, tabulation ou retour chariot sont automatiquement prefixes par `'` pour empecher l'execution de formules dans les tableurs (Excel, Calc).

Le fichier exporte recoit automatiquement des permissions restrictives (proprietaire uniquement).

### 13.5. Export JSON

Exporte le coffre complet au format JSON avec des listes separees par type (`entries`, `appEntries`, `sshKeyEntries`). Les donnees ne sont pas chiffrees. Le fichier exporte recoit des permissions restrictives.

### 13.6. Export sauvegarde chiffree

Cree une copie du fichier coffre chiffre (`.enc`). Ce fichier ne peut etre ouvert qu'avec le mot de passe maitre correspondant. C'est le **moyen le plus sur** de sauvegarder vos donnees.

### 13.7. Specificites Android

Sur Android, l'import et l'export utilisent le **Storage Access Framework (SAF)** : un selecteur de fichiers systeme permet de choisir l'emplacement. L'application n'a pas besoin de permissions de stockage globales.

---

## 14. Synchronisation distante

La synchronisation SFTP est disponible sur **desktop et Android**. Elle permet de maintenir le coffre synchronise entre plusieurs appareils via un serveur SFTP. La synchronisation porte sur les trois types d'entrees. Les deux plateformes utilisent le meme moteur et suivent les memes regles : les sections 14.3 a 14.5 valent pour les deux, sauf mention contraire, et 14.6 precise ce qui est propre a Android.

### 14.1. Modes de stockage

| Mode | Description |
|------|-------------|
| **Local uniquement** (defaut) | Le coffre est stocke uniquement sur la machine locale |
| **Serveur distant** | Le coffre est synchronise avec un serveur SFTP |

### 14.2. Configuration SFTP

**Acces** : Fichier > Parametres > onglet Synchronisation (desktop) | Reglages > Serveur et cle SSH (Android)

| Parametre | Description | Defaut |
|-----------|-------------|--------|
| Mode de stockage | Local uniquement / Serveur distant | Local |
| Hote | Adresse du serveur SFTP | -- |
| Port | Port SSH | 22 |
| Utilisateur SSH | Nom d'utilisateur sur le serveur | -- |
| Cle privee SSH | Chemin vers la cle privee (authentification par cle uniquement) | -- |
| Source de la cle SSH | Fichier externe ou cle du coffre-fort (desktop) | Fichier |
| Repertoire distant | Dossier de stockage sur le serveur (desktop : `/coffres` est proposé à la première configuration) | `/vault/data` |

Le bouton **Tester la connexion** permet de verifier la configuration. Sur desktop, il ne fait qu'un essai par clic et
dit précisément ce qui ne va pas : serveur injoignable, clé refusée, répertoire absent, accès refusé, serveur non
compatible.

**Réglages côté serveur** : port 22, un utilisateur dédié limité au SFTP, un répertoire distant tel que `/coffres`, et
une clé SSH par appareil. Sur desktop : créer une clé ED25519 dans l'onglet **Clés SSH**, choisir **Depuis le coffre**
comme source, puis **Copier la clé publique** pour l'ajouter sur le serveur.

> **Note** : seule l'authentification par cle SSH est supportee. L'authentification par mot de passe n'est pas disponible.

> Sur desktop, la cle SSH peut etre un fichier externe ou une cle stockee dans le coffre-fort (selection via boutons radio dans les parametres SFTP). En mode fichier, la validation requiert que le fichier existe et soit lisible.

> **Verification de l'identite du serveur** : la cle d'hote du serveur SFTP est verifiee pour prevenir les attaques de l'homme du milieu (MITM). Sur desktop, la verification s'appuie sur `~/.ssh/known_hosts` : pour un serveur inconnu, l'application montre son empreinte SHA-256 et ne l'enregistre qu'après confirmation ; si la clé d'un serveur connu change, elle alerte et refuse, sans proposer de passer outre. Sur Android, la cle d'hote est **epinglee** : a la premiere connexion, l'utilisateur doit confirmer la cle presentee ; si une cle deja epinglee change ensuite, un avertissement explicite est affiche et la connexion est bloquee.

### 14.3. Déroulement

La synchronisation est automatique au déverrouillage, quelques secondes après chaque enregistrement, puis toutes les
cinq minutes.

**Desktop** : **Outils > Synchroniser maintenant** la lance à la main. L'état s'affiche dans la barre de
statut ; l'infobulle en donne la raison et l'heure du dernier succès. Aucune fenêtre ne s'ouvre d'elle-même : les
questions attendent un clic sur l'état ou une synchronisation manuelle.

| État | Signification | Au clic |
|------|---------------|---------|
| Mode local | Aucun serveur | Ouvre les réglages |
| À jour, En attente, Synchronisation… | Tout va bien | Synchronise |
| Hors ligne | Le serveur ne répond pas ; nouvel essai automatique | Réessaie |
| Conflits | Des entrées ont été changées des deux côtés | Demande quelle version garder |
| Mot de passe changé ailleurs | Voir 15, propagation multi-appareils | Demande le nouveau |
| Erreur | Clé SSH refusée, serveur inconnu, accès refusé… | Explique et propose un nouvel essai, ou montre l'empreinte |
| Clé de coffre différente | Le coffre du serveur a été créé à part | Explique ; rien n'est écrasé |
| Coffre distant suspect | Absent, vide ou illisible alors qu'il ne devrait pas | Explique ; s'il est absent, propose de le recréer |

Après un refus de la clé SSH ou de l'identité du serveur, plus aucun essai automatique n'a lieu, même après un
redémarrage : le serveur bannit une adresse après quelques refus. Si la clé choisie a été supprimée du coffre,
l'application le dit et n'envoie rien au serveur.

**Fermeture** : la fenêtre disparaît tout de suite. S'il reste une modification à envoyer, l'application y consacre au
plus dix secondes en arrière-plan. **Verrouillage** : immédiat ; le reste partira au prochain déverrouillage.

**Modification pendant une synchronisation** : si l'entrée ouverte dans un formulaire est changée ou supprimée par un
autre appareil, l'application le signale à l'enregistrement et demande quoi garder.

### 14.4. Mode hors-ligne

Les modifications restent dans le coffre local et partent dès que le serveur répond.

### 14.5. Gestion des conflits (fusion bidirectionnelle)

Ce qui n'a changé que d'un côté est repris sans rien demander. Une entrée changée des deux côtés, ou
modifiée d'un côté et supprimée de l'autre, est un conflit. Les deux versions sont montrées côte à côte, champs
différents seulement, secrets masqués. Pour chacune : garder la version de cet appareil, celle du serveur, ou les deux (en cas
de suppression : garder ou supprimer). Rien n'est choisi d'avance ; fermer la fenêtre remet à plus tard et rien n'est
perdu.

### 14.6. Particularites d'Android

**Mise en place**

1. Reglages > Cles SSH : generer une cle ED25519, puis **Partager la cle publique** et l'autoriser sur le serveur. La cle privee reste dans le coffre.
2. Reglages > Serveur et cle SSH > **Serveur distant** : hote, port `22`, un utilisateur dedie, la cle, et le repertoire distant (par exemple `/coffres`). Ces reglages sont enregistres et utilises en quittant cet ecran, pas pendant la saisie. Un verrouillage avant cela (ecran eteint compris) abandonne la saisie.
3. **Tester la connexion** (avec les valeurs affichees) : comparer l'empreinte affichee a celle du serveur avant d'approuver. Un appui ne fait qu'un seul essai.

Le telephone et l'ordinateur doivent partir du **meme** coffre (copie du fichier `.enc`), sinon l'etat « Coffre different sur le serveur » s'affiche et rien n'est modifie.

**Quand** : au deverrouillage, des chaque enregistrement, toutes les 5 minutes, au retour dans l'application, et a la demande. En passant en arriere-plan, une modification pas encore envoyee repart tout de suite, sans retarder le verrouillage. Si le systeme arrete l'application avant la fin de l'envoi (une a deux secondes), la modification reste dans le coffre du telephone et part au deverrouillage suivant. Rien ne tourne quand le coffre est verrouille.

**Etat affiche dans la barre de titre du coffre** et dans les reglages (toucher pour l'explication, la derniere synchro et les actions). Un bandeau s'ajoute au-dessus de la liste quand une reponse est attendue :

| Etat | Que faire |
|------|-----------|
| Coffre a jour, en attente, en cours, hors ligne | Rien : les modifications sont gardees et partiront seules |
| Choix a faire | Choisir la version a garder pour chaque entree |
| Mot de passe maitre change sur un autre appareil | Saisir le nouveau, ou garder celui de cet appareil |
| Erreur de synchro | Lire la cause. Si la cle SSH ou l'identite du serveur est en cause, plus aucun essai automatique n'est fait |
| Coffre du serveur a verifier | Le coffre distant est absent, vide ou abime : il n'est ni utilise ni remplace sans confirmation |

Une synchronisation automatique n'ouvre pas de fenetre, sauf pour demander le mot de passe maitre change sur un autre appareil, une fois par ouverture du coffre.

**Conflits** : une entree changee des deux cotes, ou supprimee d'un cote et modifiee de l'autre, attend un choix : version de cet appareil, version du serveur, ou les deux. Cela vaut pour les trois types. Les choix se font a la suite, puis s'appliquent ensemble. Quitter l'ecran reporte le choix ; les deux versions sont conservees. Chaque version porte sa date, et la plus recente est signalee. Deux boutons remplissent tous les choix d'un coup, avec la version de cet appareil ou celle du serveur ; le nombre de suppressions est annonce avant d'appliquer. Les secrets sont masques par defaut et une cle privee n'est jamais affichee.

**Entree ouverte en modification** : si une nouvelle version arrive pendant la saisie, l'application le signale a l'enregistrement et demande laquelle garder.

**Mot de passe maitre change ailleurs** : l'ancien ouvre encore le coffre sur ce telephone tant que le nouveau n'a pas ete saisi. Une fois adopte, le deverrouillage par empreinte est desactive et peut etre reactive dans les parametres.

---

## 15. Parametres

**Acces** : Fichier > Parametres

### 15.1. Onglet General

| Parametre | Description | Valeurs |
|-----------|-------------|---------|
| Langue | Langue de l'interface | Francais / English |
| Theme | Apparence visuelle | Systeme / Clair / Sombre |
| Dossier de travail | Emplacement de stockage des coffres (voir [4.1](#41-dossier-de-travail-workspace)) | Bouton « Changer… » (deconnecte) |
| Afficher les favicons | Recupere et affiche l'icone (favicon) de chaque site | Active / Desactive (defaut : active) |

Le theme **Systeme** detecte automatiquement le theme clair ou sombre de l'OS.

Le changement de theme prend effet immediatement. Le changement de langue reconstruit l'interface.

Lorsque l'option **Afficher les favicons** est desactivee, aucune icone de site n'est recuperee ni affichee : l'application n'effectue alors **aucune requete reseau** pour les favicons. Les favicons sont sinon recuperes directement depuis le serveur de chaque site (`/favicon.ico`) en HTTPS, sans passer par un service tiers.

### 15.2. Onglet Securite

| Parametre | Description | Plage | Defaut |
|-----------|-------------|-------|--------|
| Verrouillage automatique | Delai d'inactivite avant verrouillage | 1 a 60 minutes | 15 min |
| Effacement presse-papiers | Delai d'effacement apres copie d'un mot de passe | 5 a 120 secondes | 30 s |
| Deverrouillage biometrique (Android) | Active/desactive le deverrouillage par empreinte digitale | ON / OFF | OFF |

Sur Android, les deux delais se choisissent parmi des durees courantes : 1, 5, 15, 30 ou 60 minutes, et 10, 30, 60 ou 120 secondes. Une autre valeur deja reglee reste proposee.

#### Deverrouillage biometrique (Android uniquement)

Cette option n'apparait que si l'appareil dispose d'un capteur biometrique compatible (BIOMETRIC_STRONG). Pour l'activer :

1. Activer le toggle **Deverrouillage biometrique** dans les parametres
2. Saisir le mot de passe maitre pour confirmation
3. Enregistrer l'empreinte digitale via la boite de dialogue systeme

Une fois active, l'ecran de connexion propose un bouton **Deverrouiller par empreinte** et declenche automatiquement la verification biometrique a la selection de l'utilisateur.

**Invalidation automatique** : les donnees biometriques sont effacees dans les cas suivants :
- Changement du mot de passe maitre (invalidation proactive)
- Modification des empreintes enregistrees sur l'appareil (cle AndroidKeyStore invalidee)
- Desactivation manuelle du toggle dans les parametres

Apres invalidation, l'utilisateur doit se reconnecter avec son mot de passe maitre et reactiver la biometrie.

### 15.3. Onglet Synchronisation

Voir la section [Synchronisation distante](#14-synchronisation-distante).

---

## 16. Changement du mot de passe maitre

**Acces** : Edition > Changer mot de passe maitre

### Procedure

1. Saisir l'**ancien mot de passe** (verifie par re-dechiffrement du coffre)
2. Saisir le **nouveau mot de passe** (memes exigences que lors de la creation)
3. **Confirmer** le nouveau mot de passe
4. Valider

### Fonctionnement interne

Le changement de mot de passe ne re-chiffre **pas** l'ensemble des donnees : seule la cle de donnees (DEK) est re-encapsulee (re-chiffree par la cle derivee du nouveau mot de passe). L'operation est donc quasi instantanee, quelle que soit la taille du coffre.

**Propagation multi-appareils**, sur desktop et sur Android : l'application signale que le mot de passe a changé ailleurs et demande le
nouveau avant de l'adopter ; on peut aussi garder celui de cet appareil. En attendant, l'ancien reste valable et les entrées
continuent de se synchroniser. À l'écran de connexion, le nouveau mot de passe est accepté directement. Un mot de passe
déjà remplacé n'est plus accepté : si le serveur ressort un ancien fichier, l'application ne propose pas d'y revenir.
Sur Android, adopter le nouveau désactive le déverrouillage par empreinte, à réactiver dans les paramètres.

**Ce que ce changement ne fait pas.** La clé des données reste la même. Une ancienne copie du fichier (sauvegarde,
export, fichier gardé par le serveur) s'ouvre donc toujours avec l'ancien mot de passe, et qui a déjà ouvert le coffre
peut garder la clé des données et lire aussi les versions suivantes. Changer de mot de passe protège contre
quelqu'un qui pourrait l'apprendre, pas contre quelqu'un qui a déjà ouvert le coffre.

### Appareil volé

Si le coffre a pu être ouvert sur l'appareil (session restée ouverte, mot de passe connu), changer le mot de passe
maître ne suffit pas :

1. Retirer du serveur les clés SSH de **tous** les appareils, pas seulement celle de l'appareil volé : le coffre est
   commun et contient les clés qui y ont été créées. Retirer aussi l'appareil du réseau privé (VPN) s'il y a accès.
2. Repartir d'un coffre **neuf**, avec un autre mot de passe maître : lui seul a une nouvelle clé des données. Y
   importer les entrées, supprimer les clés SSH importées, puis en créer de nouvelles et les autoriser. Remplacer le
   fichier du serveur, puis copier ce nouveau coffre sur chaque appareil.
3. Changer les mots de passe des comptes et les codes PIN qu'il contenait.

Si le coffre était verrouillé et le mot de passe maître inconnu du voleur, il reste chiffré. Retirer la clé SSH et l'accès
réseau de cet appareil est quand même prudent, et changer les mots de passe importants l'est aussi.

---

## 17. Securite

### 17.1. Chiffrement

- **Algorithme** : AES-256-GCM (chiffrement authentifie)
- **Derivation de cle** : PBKDF2-HMAC-SHA256 avec 600 000 iterations et sel de 32 octets
- **Architecture** : chiffrement par enveloppe (DEK/KEK) separant la cle de donnees de la cle derivee du mot de passe

### 17.2. Protection du mot de passe maitre

- Politique stricte : minimum 12 caracteres, 4 types requis, rejet des mots de passe courants (93 mots de passe connus incluant des variantes francaises comme "motdepasse")
- Le mot de passe n'est **jamais conserve en memoire** apres l'authentification
- Manipulation en `char[]` (pas en `String`) pour permettre l'effacement explicite
- Comparaison a temps constant contre la liste de mots de passe courants (empeche les attaques par canal auxiliaire de timing)
- Sur Android, les formulaires contenant des mots de passe effacent automatiquement leurs donnees a la destruction du ViewModel

### 17.3. Verrouillage automatique

Apres une periode d'inactivite configurable (defaut : 15 minutes), le coffre se verrouille automatiquement. Les cles sont effacees de la memoire et l'ecran de connexion est affiche.

L'inactivite est detectee par l'absence d'evenements clavier et souris.

### 17.4. Presse-papiers

Lorsqu'un mot de passe ou un identifiant est copie :
- Le presse-papiers est automatiquement efface apres le delai configure (defaut : 30 secondes)
- Le presse-papiers est egalement efface au verrouillage et a la fermeture de l'application
- Sur Android, l'extinction de l'ecran vide toujours le presse-papiers, meme si le coffre est deja verrouille. Au delai et au verrouillage, ce qui a ete copie depuis une autre application est laisse, sauf quand le gestionnaire est en arriere-plan : Android 10 et suivants lui cachent alors le contenu, et il efface dans le doute
- Sur Android 13+ (API 33), le flag `EXTRA_IS_SENSITIVE` empeche l'affichage du contenu dans la previsualisation du presse-papiers

### 17.5. Masquage des mots de passe

- Les mots de passe sont masques par defaut dans tous les affichages
- Le devoilement est temporaire : **retour automatique au masquage apres 30 secondes**. Sur Android, un passage en arriere-plan masque aussi
- L'ecran de connexion et le formulaire de creation d'utilisateur disposent d'une case a cocher pour afficher/masquer le mot de passe

### 17.6. Securite des fichiers

- Tous les fichiers sensibles (coffres, configuration, cle) ont des permissions restreintes au proprietaire uniquement
  - Linux/macOS : `rw-------` (600) pour les fichiers, `rwx------` (700) pour les repertoires
  - Windows : ACL limitee au proprietaire (avec preservation de SYSTEM)
- Ecriture atomique (fichier temporaire + permissions + renommage) pour prevenir la corruption
- Les fichiers exportes en clair recoivent egalement des permissions restrictives

### 17.7. Aucune recuperation

Par conception, il n'existe **aucun mecanisme de recuperation** du mot de passe maitre. Cela garantit qu'un attaquant ne peut pas contourner le chiffrement. Il est recommande de conserver une sauvegarde chiffree du coffre en lieu sur.

---

## 18. Raccourcis clavier

| Raccourci | Action |
|-----------|--------|
| `Ctrl+N` | Nouvelle entree (type adapte a l'onglet actif) |
| `Suppr` | Supprimer l'entree selectionnee |
| `F5` | Actualiser l'affichage |
| `Entree` (ecran de connexion) | Se connecter |
| Double-clic sur une entree | Modifier l'entree |
| Clic droit sur une entree | Menu contextuel (modifier, supprimer, copier, ouvrir URL, dupliquer) |
| `Ctrl+Clic` / `Shift+Clic` | Selection multiple d'entrees |

---

## 19. Verification des mises a jour

L'application verifie automatiquement la disponibilite de nouvelles versions via l'API GitHub Releases.

### 19.1. Desktop

- **Verification automatique** : au lancement et toutes les 5 minutes en arriere-plan
- **Verification manuelle** : lien **Verifier les mises a jour** sur l'ecran de connexion
- **Notification** : une barre jaune non intrusive apparait en haut de la fenetre principale si une mise a jour est disponible, avec un bouton pour ouvrir la page de release
- La barre de notification est masquable (bouton X)

### 19.2. Android

- **Verification automatique** : a l'ouverture de l'ecran de connexion
- **Notification** : une boite de dialogue s'affiche automatiquement si une mise a jour est disponible, avec les options **Telecharger** (ouvre le navigateur vers la page GitHub) ou **Plus tard**
- **Icone de mise a jour** : tant qu'une version plus recente est disponible (et non installee), une icone reste affichee en haut a droite de l'ecran de connexion ; un appui rouvre la boite de dialogue

### 19.3. Securite

- Les URLs sont validees avant ouverture (seul le domaine `https://github.com/` est accepte)
- La taille maximale de la reponse API est limitee a 1 Mo pour prevenir les attaques par depassement de memoire
- La comparaison de version gere le format semantique (major.minor.patch) et ignore les suffixes pre-release (ex: `-rc1`)

---

## 20. Service d'auto-remplissage (Android)

Android 8.0+ (API 26) propose un framework d'auto-remplissage (Autofill) que Password Manager integre pour remplir automatiquement les champs de connexion dans les applications et navigateurs.

> **Note** : le service d'auto-remplissage ne recherche des correspondances que parmi les **entrees mot de passe**. Les entrees application ne sont pas proposees en suggestions d'auto-remplissage.

### Activation

**Acces** : Parametres > Activer le service d'auto-remplissage

Ce bouton ouvre les parametres systeme Android pour selectionner Password Manager comme service d'auto-remplissage.

### Fonctionnement

1. Lorsqu'une application affiche un formulaire de connexion, Android interroge le service d'auto-remplissage
2. Le service analyse les champs du formulaire (par hints d'auto-remplissage puis heuristiques)
3. Les entrees du coffre sont comparees par correspondance de suffixe de domaine (ex. `login.example.com` correspond a `example.com`) ou nom de package
4. Si le coffre est verrouille, une invite d'authentification est affichee
5. Si le coffre est deverrouille, jusqu'a 5 suggestions sont proposees

### Securite

- Le service n'enregistre jamais automatiquement de nouvelles credentials (pas de `onSaveRequest`)
- Les mots de passe `char[]` sont effaces immediatement apres conversion en `AutofillValue`
- Le service ne fonctionne que si le coffre est deverrouille (sinon, redirection vers l'ecran de connexion)

---

## 21. Structure des donnees utilisateur

Les donnees de l'application sont stockees dans le repertoire `~/.password-manager/` :

```
~/.password-manager/
+-- data/
    +-- config.properties              # Configuration de l'application
    +-- .config_key                    # Cle de chiffrement de la configuration
    +-- vaults/
        +-- vault_alice.enc            # Coffre chiffre de l'utilisateur "alice"
        +-- vault_alice.enc.bak        # Sauvegarde automatique
        +-- vault_bob.enc              # Coffre chiffre de l'utilisateur "bob"
```

### Fichier de configuration

`data/config.properties` stocke les preferences (langue, theme, parametres de securite) et la configuration SFTP. Les identifiants SFTP sont chiffres au repos.

### Fichiers coffre

Chaque utilisateur dispose d'un fichier `.enc` distinct, chiffre independamment avec son propre mot de passe maitre. Des sauvegardes automatiques (`.bak`) sont creees a chaque modification (3 fichiers max conserves).

### Portabilite

Pour migrer vers un autre poste :
1. Exportez une **sauvegarde chiffree** (Fichier > Exporter sauvegarde chiffree)
2. Copiez le fichier `.enc` sur le nouveau poste dans `~/.password-manager/data/vaults/`
3. Connectez-vous avec votre mot de passe maitre habituel

Alternativement, utilisez la **synchronisation SFTP** (desktop et Android) pour maintenir le coffre synchronise entre plusieurs appareils.

---

## 22. Differences entre plateformes

| Fonctionnalite | Desktop | Android |
|---|---|---|
| Coffre-fort chiffre AES-256-GCM + AAD | Oui | Oui |
| Entrees mot de passe | Oui (page Mots de passe) | Oui (onglet Mots de passe) |
| Entrees application | Oui (page Applications) | Oui (onglet Applications) |
| Entrees cle SSH | Oui (CRUD complet, favoris, generation, import fichier PEM + creation manuelle — Parametres > Cles SSH) | Oui (creation, generation, import fichier/texte, suppression — Parametres > Gerer les cles SSH ; pas d'edition ni de favoris) |
| Navigation entre types | Barre laterale de navigation | Selecteur de page deroulant + HorizontalPager (2 pages) + ecran dedie SSH |
| CRUD entrees | Oui (tous types) | Oui (tous types) |
| Dupliquer une entree | Oui (clic droit, mots de passe et applications) | Oui (bouton, mots de passe et applications) |
| Favoris (etoile, tri prioritaire) | Oui (tous types) | Oui (mots de passe et applications ; pas les cles SSH) |
| Filtres avances (categorie, force, date, favoris) | Oui | Oui (FilterChips, categorie et force **multi-selection**) |
| Favicons des sites web | Oui (sur la carte d'entree ; desactivable dans les parametres) | Oui (avatar dans la carte d'entree ; desactivable dans les parametres) |
| Generateur de mots de passe | Oui | Oui |
| Analyse de securite + HIBP | Oui (entrees mot de passe uniquement) | Oui (entrees mot de passe uniquement) |
| Import/export unifie (CSV/JSON/.enc) | Fichier > Importer.../Exporter... | Menu overflow > Importer.../Exporter... (SAF) |
| Import sauvegarde chiffree | Oui, sans rien ecraser | Oui, sans rien ecraser |
| Recherche en temps reel | Oui (champs adaptes au type d'entree) | Oui (champs adaptes au type d'entree) |
| Tri | Menu de tri (icone ; criteres incl. dates creation/modification, sens croissant/decroissant) | Menu de tri (incl. force, dates creation/modification) + sens croissant/decroissant ; favoris toujours en tete |
| Filtrage par categorie | Chips de filtres, multi-selection (mots de passe uniquement) | Feuille de filtres, multi-selection (mots de passe uniquement) |
| Selection multiple + operations en masse | Oui (menu "Actions..." : supprimer, categorie, favoris) | Oui (appui long + menu "Actions..." : supprimer, categorie, favoris) |
| Menu contextuel (clic droit) | Oui (actions adaptees au type d'entree) | Non |
| Gestion des categories | Ajout et suppression via Parametres > Categories | Ecran dedie (Parametres > Gerer les categories) |
| Verification des mises a jour | Auto (5 min) + manuel (ecran connexion) | Auto a l'ouverture de la connexion (dialog + icone persistante) |
| URL cliquable dans le detail | Oui (Desktop.browse) | Oui (UriHandler) |
| Themes Systeme/Clair/Sombre | FlatLaf | Material 3 (Dynamic Colors Android 12+) |
| Verrouillage automatique | Oui (evenements AWT) | Oui (ProcessLifecycleOwner) |
| Verrouillage ecran eteint | Non | Oui (BroadcastReceiver ACTION_SCREEN_OFF) |
| Presse-papiers securise | SecureClipboard (char[], wipe on lostOwnership) | EXTRA_IS_SENSITIVE + clear on screen-off |
| Anti brute-force | Oui | Oui |
| Synchronisation SFTP bidirectionnelle | Oui, automatique (tous types, moteur `SyncEngine`) | Oui, automatique (tous types, moteur `SyncEngine`) |
| Verification de la cle d'hote SFTP | known_hosts, empreinte à confirmer, alerte si elle change | Epinglage + confirmation 1re connexion / alerte MITM |
| Dossier de travail configurable (workspace) | Oui (dossier libre + recents, selecteur au login et parametres) | Oui (via SAF, visible dans les fichiers, persistant apres desinstallation) |
| Service d'auto-remplissage (Autofill) | Non | Oui (API 26+, entrees mot de passe uniquement) |
| Injection de dependances | N/A (gestion manuelle) | Hilt/Dagger |
| Stockage configuration | `config.properties` chiffre | EncryptedSharedPreferences |
| Raccourcis clavier | Oui | N/A |
| Distribution | JRE embarque (jlink) | APK |
| Langue | Changeable dans l'app | Changeable dans l'app (AppCompatDelegate + locales_config) |
