# Décisions

Choix arrêtés par l'utilisateur pour ce projet. Une ligne datée par décision.

- 2026-12-28 — Synchronisation : SFTP automatique, avec un coffre local complet sur chaque appareil. Le serveur est aveugle : il ne voit que le fichier chiffré.
- 2026-12-28 — La bibliothèque `vault-crypto` peut devenir publique avec ce dépôt, sous le nom « Loken314r-vault-crypto » (Loken314r est le pseudo de l'auteur).
- 2026-12-28 — Le SDK Android est installé sur le PC de développement, pour lancer les tests Android sans attendre la CI.
- 2026-12-28 — Vrai conflit sur une entrée (modifiée des deux côtés) : l'appli demande toujours quelle version garder, elle ne décide jamais seule. Vaut pour tous les types d'entrées.
- 2026-12-28 — Android : Tink 1.8.0 (`tink-android`) gardée comme dépendance déclarée, pour les clés SSH ED25519. Elle était déjà embarquée par `security-crypto`, dans la même version.
- 2026-12-29 — Contenu des versions : la v1.7.0 réunit la synchronisation SFTP automatique, la refonte du design sur PC et Android et les petits correctifs déjà faits. Les corrections issues de l'audit complet vont dans la v1.8.0.
