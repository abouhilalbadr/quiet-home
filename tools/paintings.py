#!/usr/bin/env python3
"""Rebuilds art/paintings.tsv, the paintings the screensaver can show.

Paintings come from the Art Institute of Chicago's collection, and only those the museum marks public
domain (their data is CC0). The pictures themselves are downloaded by the TV from Wikimedia Commons,
which hosts the museum's public-domain scans: Wikidata links each artwork's Art Institute ID (P4610)
to its Commons file (P18). Only landscape paintings are kept, so they fill a 16:9 screen with little
cropping.

The screensaver is meant to be calm, so paintings of people or animals are left out: first those the
museum tags with such subjects, then the ones in art/excluded.txt, picked out by eye because the tags
miss small figures (folding screens are left out there too: they're photographed with their frames). Check any new paintings this adds by eye too, and add those to excluded.txt.

    python3 tools/paintings.py      (needs internet, takes about half a minute)
"""
import json, os, re, time, urllib.parse, urllib.request

UA = "QuietHome/1.0 (https://github.com/abouhilalbadr/quiet-home)"
MIN_RATIO = 1.15  # width / height
ART = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "art")
OUT = os.path.join(ART, "paintings.tsv")
EXCLUDED = os.path.join(ART, "excluded.txt")

# Museum subject tags that mean people or animals are in the picture.
LIVING = re.compile(r"\b(m[ae]n|wom[ae]n|figures?|people|child(ren)?|boy|girl|portraits?|saints?|jesus|virgin|madonna|"
                    r"mary|soldiers?|nudes?|boatman|fisherman|peasants?|bathers|dancers|family|mother|gods|"
                    r"king|monks|farmers|hunters?|shepherds|animals?|horses?|dogs?|cats|cows|cattle|sheep|"
                    r"goats|birds?|ducks|geese|fish|deer|lions|oxen|pigs|chicken|roosters|insects|monkeys|"
                    r"elephants|donkeys|swans)\b")

QUERY = """SELECT ?artic ?image WHERE {
  ?item wdt:P4610 ?artic; wdt:P31 wd:Q3305213; wdt:P18 ?image.
}"""


def get(url, headers=None):
    req = urllib.request.Request(url, headers=dict({"User-Agent": UA}, **(headers or {})))
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.load(r)


def main():
    url = "https://query.wikidata.org/sparql?" + urllib.parse.urlencode({"query": QUERY})
    rows = get(url, {"Accept": "application/sparql-results+json"})["results"]["bindings"]
    files = {}
    for b in rows:
        artic = b["artic"]["value"]
        if artic.isdigit() and artic not in files:
            files[artic] = urllib.parse.unquote(b["image"]["value"].split("/Special:FilePath/")[-1])

    excluded = set()
    if os.path.exists(EXCLUDED):
        for line in open(EXCLUDED, encoding="utf-8"):
            line = line.split("#")[0].strip()
            if line: excluded.add(line)

    ids, out = sorted(files, key=int), []
    for i in range(0, len(ids), 100):
        url = ("https://api.artic.edu/api/v1/artworks?limit=100&ids=" + ",".join(ids[i:i + 100])
               + "&fields=id,title,artist_title,date_display,is_public_domain,thumbnail,artwork_type_title,"
               + "subject_titles,term_titles")
        for a in get(url, {"AIC-User-Agent": UA})["data"]:
            t = a.get("thumbnail") or {}
            if not (a.get("is_public_domain") and a.get("artwork_type_title") == "Painting"):
                continue
            if not (t.get("width") and t.get("height")) or t["width"] / t["height"] < MIN_RATIO:
                continue
            tags = (a.get("subject_titles") or []) + (a.get("term_titles") or [])
            if str(a["id"]) in excluded or any(LIVING.search(x.lower()) for x in tags):
                continue
            clean = lambda s: " ".join(str(s or "").split())
            out.append([str(a["id"]), clean(a["title"]), clean(a.get("artist_title")),
                        clean(a.get("date_display")), files[str(a["id"])]])
        time.sleep(1)  # the Art Institute asks for no more than 60 requests a minute

    out.sort(key=lambda r: int(r[0]))
    with open(OUT, "w", encoding="utf-8") as f:
        f.write("# id\ttitle\tartist\tdate\tcommons_file  (from tools/paintings.py)\n")
        for r in out:
            f.write("\t".join(r) + "\n")
    print(f"{len(out)} paintings written to art/paintings.tsv")


if __name__ == "__main__":
    main()
