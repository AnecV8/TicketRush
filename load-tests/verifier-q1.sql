-- Contrôle de Q1 après le test k6 : aucune place vendue deux fois, aucun billet de trop.
-- docker exec -i ticketrush-postgres-1 psql -U ticketrush -d ticketrush < load-tests/verifier-q1.sql
SET search_path = reservation;

\echo '1. Places vendues et billets (doivent être égaux, et au plus le nombre de places)'
SELECT (SELECT count(*) FROM place) AS places,
       (SELECT count(*) FROM place WHERE statut = 'VENDUE') AS vendues,
       (SELECT count(*) FROM billet) AS billets;

\echo '2. Places attribuées à plusieurs réservations confirmées (doit être vide)'
SELECT pr.place_id, count(*) AS confirmations
FROM place_reservee pr JOIN reservation r ON r.id = pr.reservation_id
WHERE r.statut = 'CONFIRMEE'
GROUP BY pr.place_id HAVING count(*) > 1;

\echo '3. Réservations par statut'
SELECT statut, count(*) FROM reservation GROUP BY statut ORDER BY statut;

\echo '4. Verdict'
SELECT CASE
         WHEN (SELECT count(*) FROM billet) = (SELECT count(*) FROM place WHERE statut = 'VENDUE')
          AND (SELECT count(*) FROM billet) <= (SELECT count(*) FROM place)
          AND NOT EXISTS (SELECT 1 FROM place_reservee pr JOIN reservation r ON r.id = pr.reservation_id
                          WHERE r.statut = 'CONFIRMEE' GROUP BY pr.place_id HAVING count(*) > 1)
         THEN 'ZERO SURVENTE : OK'
         ELSE 'SURVENTE DETECTEE : ECHEC'
       END AS q1;
