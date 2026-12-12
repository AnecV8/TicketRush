# Contrats d'événements

Schémas JSON des événements publiés sur Redpanda. Règles : [section 8 du dossier d'architecture](../docs/arc42/08-concepts-transverses.md#événements).

```
contrats/
├── enveloppe.schema.json                 enveloppe commune à tous les événements
└── <contexte>/                           un dossier par topic <contexte>.evenements
    ├── <Type>.v<N>.schema.json           schéma de data, un fichier par version
    └── exemples/<Type>.v<N>.json         événement complet qui respecte ce schéma
```

## Ajouter un événement

1. Créer `<contexte>/<Type>.v1.schema.json`.
2. Créer `<contexte>/exemples/<Type>.v1.json`, avec `source` égal au contexte.

## Faire évoluer un événement

- Ajouter un champ optionnel : modifier le fichier de la version existante.
- Supprimer, renommer, changer le type d'un champ, ou ajouter un champ obligatoire : créer `<Type>.v<N+1>.schema.json` et son exemple, sans toucher à la version N.

## Vérifier

Le job CI « Contrats d'événements » valide les exemples et compare chaque schéma avec sa version sur `main`. En local, depuis ce dossier :

```
npm ci
node verifier.mjs origin/main
```