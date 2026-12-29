# Décisions

Choix arrêtés par l'utilisateur pour ce projet. Une ligne datée par décision.

- 2026-12-28 — Synchronisation : SFTP automatique, avec un coffre local complet sur chaque appareil. Le serveur est aveugle : il ne voit que le fichier chiffré.
- 2026-12-28 — La bibliothèque `vault-crypto` peut devenir publique avec ce dépôt, sous le nom « Loken314r-vault-crypto » (Loken314r est le pseudo de l'auteur).
- 2026-12-28 — Le SDK Android est installé sur le PC de développement, pour lancer les tests Android sans attendre la CI.
- 2026-12-28 — Vrai conflit sur une entrée (modifiée des deux côtés) : l'appli demande toujours quelle version garder, elle ne décide jamais seule. Vaut pour tous les types d'entrées.
- 2026-12-28 — Android : Tink 1.8.0 (`tink-android`) gardée comme dépendance déclarée, pour les clés SSH ED25519. Elle était déjà embarquée par `security-crypto`, dans la même version.
- 2026-12-29 — Contenu des versions : la v1.7.0 réunit la synchronisation SFTP automatique, la refonte du design sur PC et Android et les petits correctifs déjà faits. Les corrections issues de l'audit complet vont dans la v1.8.0.
- 2026-12-29 — Design de la v1.7.0 : direction « Rangé » sur Android ; sur PC, deux affichages au choix dans les réglages, « liste » (trois volets) et « tableau ».
- 2026-12-29 — Conflits, sur PC et Android : on peut appliquer en une fois la version de cet appareil, ou celle du serveur, à tous les conflits. C'est toujours l'utilisateur qui choisit.
- 2026-12-29 — Police, sur PC et Android : les caractères proches (O et 0 ; I, l, 1 et |) doivent se distinguer facilement.
- 2026-12-29 — La v1.7.0 comprend aussi l'effacement du presse-papiers sur PC et les défauts trouvés sur les deux applis pendant l'étude du design.
- 2026-12-29 — macOS n'est pas utilisé par l'auteur : ses tests ne bloquent plus ni une fusion ni une publication. L'archive macOS reste publiée quand ses tests passent.
