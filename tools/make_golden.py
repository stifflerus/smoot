#!/usr/bin/env python3
"""Record GNU units output as golden data for the Kotlin port.

Usage: make_golden.py <units-binary> <data-dir> <output-file>

Runs the reference binary non-interactively (units -f definitions.units [-v] [-d N] have [want])
for every query in tools/corpus.txt, at default and -v verbosity (and again with a few -d
values), and for every unit, prefix and function name in the data files (have = name, no
want: the definition). The output file is read by GoldenTest.kt.

Each case starts with a header line "@@ <verbose>[:<digits>[:<flags>[:<system>]]]\t<have>\t<want>";
digits is left out for the default of 8. flags is "1" for -1 (one line), "t" for -t (terse,
recorded as verbose 0), "r" for -r (round unit lists), "e" for
-e (scientific), "f" for -o %.<digits>f (fixed decimals),
"G" for UNITS_ENGLISH=GB,
"S" for -S (show factor),
"s" for -s (strict), "c1" for --compact -1 (terse, but with reciprocal conversions), several of them, or empty. system is the -u unit system, left out for the default.
"""
import concurrent.futures
import os
import re
import subprocess
import sys

binary, datadir, outfile = sys.argv[1:4]
here = os.path.dirname(os.path.abspath(__file__))
defs = os.path.join(datadir, "definitions.units")
env = dict(os.environ, LC_ALL="C.utf8", LANG="C.utf8")
env.pop("UNITS_SYSTEM", None)
env.pop("UNITS_ENGLISH", None)


DIGITS = (1, 4, 15)  # extra -d values replayed over the corpus

# Number formats replayed over the corpus, as (verbose, digits, flags).
FORMATS = (
    (1, 8, "e"), (2, 8, "e"), (2, 1, "e"), (2, 4, "e"), (2, 15, "e"), (0, 8, "te"), (2, 4, "re"),
    (1, 3, "f"), (2, 3, "f"), (2, 0, "f"), (2, 15, "f"), (0, 3, "tf"), (2, 2, "rf"), (2, 0, "rf"),
)

# Unit systems (-u) and the queries replayed in each: the names and conversions they change.
SYSTEMS = ("si", "esu", "emu", "gaussian", "hlu", "natural", "natural-gauss", "planck", "planck-red", "hartree")
SYSTEM_QUERIES = [(n, "") for n in (
    "statcoulomb", "statvolt", "statampere", "gauss", "oersted", "tesla", "coulomb", "volt", "ohm",
    "abampere", "e", "c", "hbar", "k_C", "epsilon0", "mu0", "electronmass", "planckmass",
    "bohrradius", "hartree", "eV", "kg", "m", "s", "K",
)] + [
    ("1 tesla", "gauss"), ("1 C", "statcoulomb"), ("1 electronmass", "eV"), ("1 m", "bohrradius"),
    ("1 A", "abampere"), ("e^2 / (4 pi epsilon0 hbar c)", ""), ("1 V/m", "statvolt/cm"), ("3 ft", "cm"),
]


# Names that differ between the US and Britain, replayed with UNITS_ENGLISH=GB.
ENGLISH_QUERIES = [(n, "") for n in (
    "gallon", "quart", "pint", "gill", "cup", "floz", "fluidounce", "tablespoon", "teaspoon",
    "bushel", "ton", "hundredweight", "cwt", "horsepower", "brgallon", "usgallon",
)] + [("1 gallon", "liter"), ("30 mile/gallon", "km/liter"), ("1 ton", "kg"), ("1 usgallon", "gallon"), ("3.7 pint", "cup;floz")]


def run(verbose, have, want, digits=None, flags="", system=None):
    args = [binary, "-f", defs]
    if system:
        args += ["-u", system]
    if verbose == 2:
        args.append("-v")
    if "f" in flags:
        args += ["-o", f"%.{digits}f"]
    elif digits is not None:
        args += ["-d", str(digits)]
    if "e" in flags:
        args.append("-e")
    if flags == "1":
        args.append("-1")
    if "t" in flags:
        args.append("-t")  # --compact --strict --one-line --quiet
    if "s" in flags:
        args.append("-s")
    if "c" in flags:
        args.append("--compact")
    if "1" in flags and flags != "1":
        args.append("-1")
    if "r" in flags:
        args.append("-r")
    if "S" in flags:
        args.append("-S")
    args.append("--")  # so inputs like "-3 m" are not read as options
    args.append(have)
    if want:
        args.append(want)
    case_env = dict(env, UNITS_ENGLISH="GB") if "G" in flags else env
    r = subprocess.run(args, env=case_env, capture_output=True, text=True, timeout=30)
    if r.returncode < 0:
        # units -r crashes when a whole unit list rounds to zero, so there is nothing to record.
        if "r" not in flags:
            raise RuntimeError(f"units crashed on {args}")
        return None
    return r.stdout.rstrip("\n")


queries = []
corpus = []
with open(os.path.join(here, "corpus.txt"), encoding="utf-8") as f:
    for line in f:
        line = line.rstrip("\n")
        if not line or line.startswith("#"):
            continue
        have, _, want = line.partition("\t")
        corpus.append((have, want))
for have, want in corpus:
    for v in (1, 2):
        queries.append((v, have, want))

names = set()
for fn in ("definitions.units", "elements.units", "currency.units", "crypto.units", "metal_prices.units", "cpi.units"):
    with open(os.path.join(datadir, fn), encoding="utf-8") as f:
        text = re.sub(r"\\\n", "", f.read())
    for line in text.split("\n"):
        line = line.split("#", 1)[0].strip()
        if not line or line.startswith("!"):
            continue
        name = line.split()[0].lstrip("+")
        name = re.sub(r"[\[(].*", "", name).rstrip("-")
        if name:
            names.add(name)
for n in sorted(names):
    queries.append((1, n, ""))
for d in DIGITS:
    for have, want in corpus:
        for v in (1, 2):
            queries.append((v, have, want, d))
for have, want in corpus:
    for v in (1, 2):
        queries.append((v, have, want, None, "1"))
    queries.append((0, have, want, None, "t"))
    for v in (1, 2):
        queries.append((v, have, want, None, "r"))
    queries.append((0, have, want, None, "tr"))
for have, want in corpus:
    for v, digits, flags in FORMATS:
        # Fixed decimals print digits past a double's precision, where the port's own gamma function differs.
        if "f" not in flags or "Gamma(" not in have:
            queries.append((v, have, want, digits, flags))
    for v, flags in ((1, "S"), (2, "S"), (0, "tS"), (2, "rS")):
        queries.append((v, have, want, None, flags))
    if "1|" in want:
        # -S matters with a number format only if that prints plain digits.
        queries += [(2, have, want, 8, "eS"), (2, have, want, 3, "fS"), (2, have, want, 0, "fS")]
    for v in (1, 2):
        queries.append((v, have, want, None, "s"))
    queries.append((0, have, want, None, "c1"))
for system in SYSTEMS:
    for have, want in SYSTEM_QUERIES:
        for v in (1, 2):
            queries.append((v, have, want, None, "", system))
for have, want in ENGLISH_QUERIES:
    for v in (1, 2):
        queries.append((v, have, want, None, "G"))

with concurrent.futures.ThreadPoolExecutor(max_workers=os.cpu_count() or 4) as ex:
    results = list(ex.map(lambda q: run(*q), queries))

recorded = [(q, res) for q, res in zip(queries, results) if res is not None]
with open(outfile, "w", encoding="utf-8") as out:
    for q, res in recorded:
        v, have, want = q[:3]
        digits = q[3] if len(q) > 3 else None
        flags = q[4] if len(q) > 4 else ""
        system = q[5] if len(q) > 5 else ""
        tag = f"{v}"
        if digits is not None or flags or system:
            tag += f":{digits if digits is not None else 8}"
        if flags or system:
            tag += f":{flags}"
        if system:
            tag += f":{system}"
        out.write(f"@@ {tag}\t{have}\t{want}\n{res}\n")
print(f"wrote {len(recorded)} cases to {outfile}, left out {len(queries) - len(recorded)} that crash units")
