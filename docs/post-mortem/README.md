# Post-mortems

Un incident fait l'objet d'un post-mortem quand il épuise le budget d'erreur d'un SLO, ou quand une panne injectée (Q8) montre un défaut d'architecture ([section 8](../arc42/08-concepts-transverses.md#slo-et-budgets-derreur)).

- **Sans reproche** : on cherche ce qui, dans le système ou dans notre façon de travailler, a permis l'incident, pas qui s'est trompé.
- **Chiffré** : impact sur les SLO et le budget d'erreur, chronologie depuis le début de la panne, avec la méthode de mesure.
- **Suivi** : chaque action a un responsable, un lien (PR, ADR, risque de la [section 11](../arc42/11-risques-dette.md)) et un état. Une correction est vérifiée en rejouant l'incident.
- Un fichier par incident : `AAAA-MM-JJ-sujet.md`.

| Date       | Incident                                                                             | Scénario | État                          |
|------------|--------------------------------------------------------------------------------------|----------|-------------------------------|
| 13/12/2026 | [Catalogue arrêté : la passerelle bloque toute l'API](2026-12-13-panne-catalogue.md) | Q8       | Corrigé (#46)                 |
