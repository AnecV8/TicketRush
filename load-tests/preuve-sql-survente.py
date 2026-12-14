"""Preuve SQL du zéro survente (ADR 0013), sans Java ni Docker : rejoue les requêtes de StockJdbc sur un PostgreSQL 16.

Usage : python preuve-sql-survente.py [places] [acheteurs] [connexions]
        (pip install "psycopg[binary]" ; base décrite par DSN ci-dessous, schéma reservation créé par V1__reservation.sql)
Résultat (14/12/2026) : 50 000 acheteurs, 5 000 places, 120 connexions : 0 place vendue deux fois, 0 interblocage.

Rejoue exactement les requêtes de StockJdbc : N acheteurs concurrents tentent de bloquer 1 à 4 places parmi P,
puis paient (accepté : vente + billet) ou non (refus : libération). Vérifie à la fin qu'aucune place n'est vendue
deux fois, qu'aucune n'est perdue et que StockEpuise n'est marqué qu'une fois.
"""
import random
import sys
import threading
import uuid

import psycopg

import os
DSN = os.environ.get("DSN", "host=localhost port=5432 user=ticketrush password=ticketrush dbname=ticketrush options='-c search_path=reservation'")
PLACES = int(sys.argv[1]) if len(sys.argv) > 1 else 500
ACHETEURS = int(sys.argv[2]) if len(sys.argv) > 2 else 5000
FILS = int(sys.argv[3]) if len(sys.argv) > 3 else 64

BLOQUER = """
WITH cible AS (
    SELECT place_id FROM place
    WHERE spectacle_id = %s AND place_id = ANY(%s) AND statut = 'LIBRE'
    ORDER BY place_id
    FOR UPDATE
)
UPDATE place p SET statut = 'BLOQUEE', reservation_id = %s
FROM cible WHERE p.place_id = cible.place_id
RETURNING p.place_id, p.categorie, p.prix_centimes
"""
VENDRE = "UPDATE place SET statut = 'VENDUE' WHERE reservation_id = %s AND statut = 'BLOQUEE'"
LIBERER = "UPDATE place SET statut = 'LIBRE', reservation_id = NULL WHERE reservation_id = %s AND statut = 'BLOQUEE'"
EMETTRE_BILLETS = """
INSERT INTO billet (place_id, reservation_id, compte, emis_le)
SELECT place_id, reservation_id, %s, now() FROM place WHERE reservation_id = %s AND statut = 'VENDUE'
"""
MARQUER_EPUISEE = """
UPDATE vente SET epuisee_le = now()
WHERE spectacle_id = %s AND epuisee_le IS NULL
  AND NOT EXISTS (SELECT 1 FROM place WHERE spectacle_id = %s AND statut <> 'VENDUE')
"""

spectacle = uuid.uuid4()
ids = [uuid.uuid4() for _ in range(PLACES)]
with psycopg.connect(DSN, autocommit=True) as c:
    c.execute("TRUNCATE billet, place_reservee, reservation, place, vente CASCADE")
    c.execute("INSERT INTO vente (spectacle_id, devise) VALUES (%s, 'EUR')", (spectacle,))
    with c.cursor() as cur:
        cur.executemany("INSERT INTO place (place_id, spectacle_id, categorie, prix_centimes) VALUES (%s, %s, 'fosse', 4500)",
                        [(i, spectacle) for i in ids])

resultats = {"bloquees": 0, "refus_409": 0, "vendues": 0, "liberees": 0, "epuisee": 0, "erreurs": []}
places_vendues_par = []  # (reservation, places) de chaque vente confirmée
verrou = threading.Lock()
compteur = iter(range(ACHETEURS))


def acheteur():
    with psycopg.connect(DSN) as c:
        while True:
            with verrou:
                n = next(compteur, None)
            if n is None:
                return
            demandees = random.sample(ids, random.randint(1, 4))
            reservation = uuid.uuid4()
            try:
                with c.transaction():
                    obtenues = c.execute(BLOQUER, (spectacle, demandees, reservation)).fetchall()
                    if len(obtenues) != len(demandees):
                        raise PlacesIndisponibles()
                    c.execute("""INSERT INTO reservation (id, compte, spectacle_id, statut, devise, montant_total_centimes,
                                 cree_le, expire_le, version) VALUES (%s, %s, %s, 'BLOQUEE', 'EUR', 0, now(),
                                 now() + interval '5 minutes', 0)""", (reservation, "compte-%d" % n, spectacle))
                with verrou:
                    resultats["bloquees"] += 1
            except PlacesIndisponibles:
                with verrou:
                    resultats["refus_409"] += 1
                continue
            except Exception as e:  # interblocage ou autre : ne doit jamais arriver
                with verrou:
                    resultats["erreurs"].append(repr(e))
                continue
            # Le paiement : 80 % acceptés, 20 % refusés (compensation : on libère).
            with c.transaction():
                if random.random() < 0.8:
                    vendues = c.execute(VENDRE, (reservation,)).rowcount
                    assert vendues == len(demandees), "une place bloquée a disparu"
                    c.execute(EMETTRE_BILLETS, ("compte-%d" % n, reservation))
                    epuisee = c.execute(MARQUER_EPUISEE, (spectacle, spectacle)).rowcount
                    with verrou:
                        resultats["vendues"] += 1
                        resultats["epuisee"] += epuisee
                        places_vendues_par.append((reservation, demandees))
                else:
                    c.execute(LIBERER, (reservation,))
                    with verrou:
                        resultats["liberees"] += 1


class PlacesIndisponibles(Exception):
    pass


fils = [threading.Thread(target=acheteur) for _ in range(FILS)]
[f.start() for f in fils]
[f.join() for f in fils]

with psycopg.connect(DSN) as c:
    vendues_en_base = c.execute("SELECT count(*) FROM place WHERE statut = 'VENDUE'").fetchone()[0]
    billets = c.execute("SELECT count(*) FROM billet").fetchone()[0]
    libres = c.execute("SELECT count(*) FROM place WHERE statut = 'LIBRE'").fetchone()[0]
    bloquees = c.execute("SELECT count(*) FROM place WHERE statut = 'BLOQUEE'").fetchone()[0]

toutes = [p for _, places in places_vendues_par for p in places]
doublons = len(toutes) - len(set(toutes))
print(f"{ACHETEURS} acheteurs, {PLACES} places, {FILS} connexions en parallèle")
print(f"réservations bloquées : {resultats['bloquees']}, refus 409 : {resultats['refus_409']}, "
      f"payées : {resultats['vendues']}, refusées puis libérées : {resultats['liberees']}")
print(f"places vendues en base : {vendues_en_base}, billets : {billets}, libres : {libres}, encore bloquées : {bloquees}")
print(f"places vendues deux fois : {doublons}, StockEpuise marqué : {resultats['epuisee']} fois, erreurs : {len(resultats['erreurs'])}")
for e in resultats["erreurs"][:5]:
    print("  ", e)
ok = doublons == 0 and billets == vendues_en_base == len(toutes) and vendues_en_base + libres + bloquees == PLACES \
    and not resultats["erreurs"] and resultats["epuisee"] <= 1 and (resultats["epuisee"] == 1) == (vendues_en_base == PLACES)
print("ZÉRO SURVENTE ✅" if ok else "ÉCHEC ❌")
sys.exit(0 if ok else 1)
