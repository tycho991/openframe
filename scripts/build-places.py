#!/usr/bin/env python3
# Builds the offline place data under core/src/main/resources/places from the GeoNames dumps.
# Usage: python3 scripts/build-places.py <cities500.zip> <alternateNamesV2.zip> <admin1CodesASCII.txt> <target folder>
#
# The dumps come from https://download.geonames.org/export/dump/ (CC BY 4.0). Run this on purpose when the data
# should be refreshed, not on every build; the output is committed. Running it twice on the same dumps gives
# byte-identical files.
#
# Download the .txt file with its timestamp (curl -R -O or wget -N): its date in SOURCE.txt is the file's modification
# time, which is the day of the download otherwise. The zip files carry their dates inside.
#
# Format (read by core/.../places/PlaceIndex.kt). Both .bin files are one gzip stream (no file name, mtime 0);
# inside, all numbers are big-endian.
#
# base.bin, every place of cities500:
#   magic        4 bytes  "OFPB"
#   version      u16      2
#   datasetId    8 bytes  first 8 bytes of the SHA-256 of everything after the header
#   placeCount   i32      N
#   countryCount u16      C (at most 256)
#   countries    C x 2 bytes  ISO 3166 alpha-2 codes, sorted; "\0\0" for places without a country
#   cells        64,801 x i32 start index of each 1°x1° cell; cell = (floor(lat) + 90) * 360 + floor(lon) + 180,
#                         with lat 90 in the row of 89° and lon 180 in the column of 179°; the last entry is N
#   lat          N x i16  latitude inside the cell in 1/10,000°, 0 to 10,000
#   lon          N x i16  longitude inside the cell in 1/10,000°, 0 to 10,000
#   country      N x u8   index into countries
#   nameOffset   N x i32  start of the name in the pool; a name ends where the next one starts
#   poolSize     i32
#   pool         poolSize bytes  UTF-8 names (GeoNames' own `name` field) in place order
#   regionCount  u16      R
#   regions      R x (u16 byte length, UTF-8)  GeoNames' name of each first-level region (admin1), sorted by "CC.code"
#   region       N x u16  index into regions, 0xFFFF without a region
#   population   N x u8   class: 0 for an unknown or zero population, else min(255, 1 + floor(16 * log10(population)))
#   searchOrder  N x i32  place indices sorted by folded name, then population class descending, then index
# Places are sorted by cell, then by GeoNames ID.
#
# names-<language>.bin, one name pack:
#   magic        4 bytes  "OFPN"
#   version      u16      2
#   datasetId    8 bytes  the datasetId of the base it belongs to
#   language     2 bytes  ISO 639-1 code
#   count        i32      M
#   entries      M x (i32 place index, u16 byte length, UTF-8 name), sorted by place index
#   regionCount  u16      R'
#   regionNames  R' x (u16 region index, u16 byte length, UTF-8 name), sorted by region index
#   searchOrder  M x i32  entry positions sorted by folded name, then population class descending, then place index
# A pack holds a name only where it differs from the base name, for places and for regions alike. Per place or
# region it takes the name of that language that is marked preferred first, then one that is not a short name, then
# the lowest alternate name ID; historic and colloquial names are skipped.
#
# Folding (the same rule as PlaceIndex.fold, checked against FOLD_CASES at the end of a run): lowercase, NFD, drop
# combining marks (Mn), replace the letters NFD does not take apart (LETTERS), turn every character that is not a
# letter (L*) or decimal digit (Nd) into a space, collapse runs of spaces and trim. Folded names are compared by
# UTF-16 code units, as Kotlin's String.compareTo does.
#
# SOURCE.txt: the dump dates, the dataset ID, the attribution, the licence and the changes made to the data. When the
# target is core/src/main/resources/places, the same text also goes to webadmin/public/licenses/GeoNames.txt, which
# the licence menu of the web UI links; a trial run into another folder leaves the repository alone.
import datetime, gzip, hashlib, io, math, os, struct, sys, unicodedata, zipfile

LANGUAGES = ["de"]
CELLS = 180 * 360
NO_REGION = 0xFFFF
LETTERS = {"ß": "ss", "æ": "ae", "œ": "oe", "ø": "o", "ł": "l", "đ": "d", "ð": "d", "þ": "th", "ı": "i"}
FOLD_CASES = [
    ("São Paulo", "sao paulo"),
    ("Łódź", "lodz"),
    ("Straße", "strasse"),
    ("Saint-Étienne", "saint etienne"),
    ("  Frankfurt (Oder) ", "frankfurt oder"),
    ("Ærøskøbing", "aeroskobing"),
    ("ISTANBUL", "istanbul"),
]


def fold(name):
    s = unicodedata.normalize("NFD", name.lower())
    s = "".join(LETTERS.get(c, c) for c in s if unicodedata.category(c) != "Mn")
    s = "".join(c if unicodedata.category(c)[0] == "L" or unicodedata.category(c) == "Nd" else " " for c in s)
    return " ".join(part for part in s.split(" ") if part)


def utf16(s):
    return s.encode("utf-16-be")


def population_class(population):
    if population <= 0:
        return 0
    return min(255, 1 + math.floor(16 * math.log10(population)))


def dump_date(z, member):
    y, m, d = z.getinfo(member).date_time[:3]
    return f"{y:04d}-{m:02d}-{d:02d}"


def lines(z, member):
    with z.open(member) as f:
        yield from io.TextIOWrapper(f, encoding="utf-8", newline="\n")


def cell_of(lat, lon):
    row = min(int(lat // 1) + 90, 179)
    col = min(int(lon // 1) + 180, 359)
    return row, col


def read_places(path):
    places = []
    with zipfile.ZipFile(path) as z:
        for line in lines(z, "cities500.txt"):
            f = line.rstrip("\n").split("\t")
            gid, name, lat, lon, country, admin1 = int(f[0]), f[1], float(f[4]), float(f[5]), f[8], f[10]
            population = int(f[14]) if f[14] else 0
            row, col = cell_of(lat, lon)
            places.append((row * 360 + col, gid, name, lat, lon, row, col, country, admin1, population))
        date = dump_date(z, "cities500.txt")
    places.sort(key=lambda p: (p[0], p[1]))
    return places, date


def read_regions(path):
    """"CC.code" -> (GeoNames name, GeoNames ID) from admin1CodesASCII.txt, and the file's modification date
    (the server's only if the download kept it, see the usage above)."""
    regions = {}
    with open(path, encoding="utf-8", newline="\n") as f:
        for line in f:
            r = line.rstrip("\n").split("\t")
            if len(r) >= 4 and r[0]:
                regions[r[0]] = (r[1], int(r[3]))
    date = datetime.datetime.fromtimestamp(os.path.getmtime(path), datetime.timezone.utc).strftime("%Y-%m-%d")
    return regions, date


def region_keys(places, regions):
    """The regions in use, sorted by key, and each place's index into them (NO_REGION without one)."""
    used = sorted({f"{p[7]}.{p[8]}" for p in places if p[8] and f"{p[7]}.{p[8]}" in regions})
    if len(used) >= NO_REGION:
        sys.exit(f"{len(used)} regions do not fit into u16")
    index = {k: i for i, k in enumerate(used)}
    return used, [index.get(f"{p[7]}.{p[8]}", NO_REGION) for p in places]


def string_table(names):
    out = []
    for name in names:
        b = name.encode("utf-8")
        out.append(struct.pack(">H", len(b)) + b)
    return b"".join(out)


def build_base(places, regions):
    countries = sorted({p[7] for p in places})
    if len(countries) > 256:
        sys.exit(f"{len(countries)} country codes do not fit into one byte")
    country_index = {c: i for i, c in enumerate(countries)}
    starts, cell = [], 0
    for i, p in enumerate(places):
        while cell <= p[0]:
            starts.append(i)
            cell += 1
    while cell <= CELLS:
        starts.append(len(places))
        cell += 1
    lat = [round((p[3] - (p[5] - 90)) * 10000) for p in places]
    lon = [round((p[4] - (p[6] - 180)) * 10000) for p in places]
    pool, offsets = bytearray(), []
    for p in places:
        offsets.append(len(pool))
        pool += p[2].encode("utf-8")
    keys, region = region_keys(places, regions)
    population = [population_class(p[9]) for p in places]
    order = sorted(range(len(places)), key=lambda i: (utf16(fold(places[i][2])), -population[i], i))
    n = len(places)
    body = b"".join([
        struct.pack(">iH", n, len(countries)),
        b"".join(c.encode("ascii").ljust(2, b"\0") for c in countries),
        struct.pack(f">{len(starts)}i", *starts),
        struct.pack(f">{n}h", *lat),
        struct.pack(f">{n}h", *lon),
        bytes(country_index[p[7]] for p in places),
        struct.pack(f">{n}i", *offsets),
        struct.pack(">i", len(pool)),
        bytes(pool),
        struct.pack(">H", len(keys)),
        string_table(regions[k][0] for k in keys),
        struct.pack(f">{n}H", *region),
        bytes(population),
        struct.pack(f">{n}i", *order),
    ])
    dataset_id = hashlib.sha256(body).digest()[:8]
    return b"OFPB" + struct.pack(">H", 2) + dataset_id + body, dataset_id, keys, population


def read_names(path, places, regions, keys):
    """Per language: the place names and the region names that differ from GeoNames' own, and the dump's date."""
    place_of = {p[1]: i for i, p in enumerate(places)}
    region_of = {regions[k][1]: r for r, k in enumerate(keys)}
    best = {lang: {} for lang in LANGUAGES}
    best_region = {lang: {} for lang in LANGUAGES}
    with zipfile.ZipFile(path) as z:
        for line in lines(z, "alternateNamesV2.txt"):
            f = line.rstrip("\n").split("\t")
            if f[2] not in best or f[6] == "1" or f[7] == "1":  # isColloquial, isHistoric
                continue
            gid = int(f[1])
            key = (0 if f[4] == "1" else 1, 1 if f[5] == "1" else 0, int(f[0]))
            for target, i in ((best[f[2]], place_of.get(gid)), (best_region[f[2]], region_of.get(gid))):
                if i is None:
                    continue
                current = target.get(i)
                if current is None or key < current[0]:
                    target[i] = (key, f[3])
        date = dump_date(z, "alternateNamesV2.txt")
    packs = {}
    for lang in LANGUAGES:
        names = sorted((i, name) for i, (_, name) in best[lang].items() if name != places[i][2])
        region_names = sorted((r, name) for r, (_, name) in best_region[lang].items() if name != regions[keys[r]][0])
        packs[lang] = (names, region_names)
    return packs, date


def build_pack(lang, dataset_id, names, region_names, population):
    order = sorted(range(len(names)), key=lambda k: (utf16(fold(names[k][1])), -population[names[k][0]], names[k][0]))
    out = [b"OFPN", struct.pack(">H", 2), dataset_id, lang.encode("ascii"), struct.pack(">i", len(names))]
    for i, name in names:
        b = name.encode("utf-8")
        out.append(struct.pack(">iH", i, len(b)) + b)
    out.append(struct.pack(">H", len(region_names)))
    for r, name in region_names:
        b = name.encode("utf-8")
        out.append(struct.pack(">HH", r, len(b)) + b)
    out.append(struct.pack(f">{len(order)}i", *order))
    return b"".join(out)


def write_gzip(path, data):
    with open(path, "wb") as raw, gzip.GzipFile(filename="", mode="wb", fileobj=raw, compresslevel=9, mtime=0) as g:
        g.write(data)


def check_fold():
    for name, expected in FOLD_CASES:
        if fold(name) != expected:
            sys.exit(f"fold({name!r}) is {fold(name)!r}, expected {expected!r}")


def main():
    if len(sys.argv) != 5:
        sys.exit("usage: build-places.py <cities500.zip> <alternateNamesV2.zip> <admin1CodesASCII.txt> <target folder>")
    cities, alternates, admin1, target = sys.argv[1:]
    check_fold()
    places, cities_date = read_places(cities)
    regions, regions_date = read_regions(admin1)
    base, dataset_id, keys, population = build_base(places, regions)
    packs, names_date = read_names(alternates, places, regions, keys)
    os.makedirs(target, exist_ok=True)
    write_gzip(os.path.join(target, "base.bin"), base)
    for lang, (names, region_names) in packs.items():
        write_gzip(os.path.join(target, f"names-{lang}.bin"), build_pack(lang, dataset_id, names, region_names, population))
    files = " and ".join(["base.bin"] + [f"names-{lang}.bin" for lang in packs])
    source = (
        "Place names: GeoNames (https://www.geonames.org/), licensed under CC BY 4.0\n"
        "(https://creativecommons.org/licenses/by/4.0/).\n"
        "\n"
        f"cities500.txt of {cities_date}, alternateNamesV2.txt of {names_date} and admin1CodesASCII.txt of\n"
        f"{regions_date} from https://download.geonames.org/export/dump/, changed by scripts/build-places.py:\n"
        f"converted into {files}, only the name, position, country, first-level region and a\n"
        "population class of each place kept, positions rounded to 1/10,000 degree, and one name per place and\n"
        "region chosen for each language pack from the alternate names (preferred names first, historic and\n"
        "colloquial names left out). The names themselves are not changed.\n"
        "\n"
        f"Dataset ID: {dataset_id.hex()}\n"
    )
    repo = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    paths = [os.path.join(target, "SOURCE.txt")]
    if os.path.realpath(target) == os.path.realpath(os.path.join(repo, "core", "src", "main", "resources", "places")):
        paths.append(os.path.join(repo, "webadmin", "public", "licenses", "GeoNames.txt"))
    for path in paths:
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write(source)
    with_region = sum(1 for p in places if p[8] and f"{p[7]}.{p[8]}" in regions)
    print(f"{len(places)} places, {len(keys)} regions ({with_region} places with a region), "
          + ", ".join(f"{len(n)} names and {len(r)} region names ({lang})" for lang, (n, r) in packs.items()))
    for name in sorted(os.listdir(target)):
        print(f"  {name}: {os.path.getsize(os.path.join(target, name))} bytes")


if __name__ == "__main__":
    main()
