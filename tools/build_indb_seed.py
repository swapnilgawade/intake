#!/usr/bin/env python3
"""Build the app's bundled food catalogue from the Indian Nutrient Databank (INDB).

Usage:
    python3 tools/build_indb_seed.py path/to/INDB.xlsx app/src/main/assets/seed/foods.json

INDB.xlsx comes from https://github.com/lindsayjaacks/Indian-Nutrient-Databank-INDB-
(Vignesh et al., Current Developments in Nutrition, 2024). It holds 1,014 Indian
recipes with nutrients per 100 g and per serving. Needs openpyxl.
"""
import json
import re
import sys

import openpyxl

# INDB column -> (app nutrient code, multiplier)
NUTRIENTS = {
    "energy_kcal": ("energy_kcal", 1),
    "protein_g": ("protein_g", 1),
    "carb_g": ("carb_g", 1),
    "fat_g": ("fat_g", 1),
    "fibre_g": ("fibre_g", 1),
    "freesugar_g": ("freesugar_g", 1),
    "sfa_mg": ("sfa_g", 0.001),
    "cholesterol_mg": ("cholesterol_mg", 1),
    "sodium_mg": ("sodium_mg", 1),
    "potassium_mg": ("potassium_mg", 1),
    "calcium_mg": ("calcium_mg", 1),
    "iron_mg": ("iron_mg", 1),
    "magnesium_mg": ("magnesium_mg", 1),
    "zinc_mg": ("zinc_mg", 1),
    "vita_ug": ("vita_ug", 1),
    "folate_ug": ("folate_ug", 1),
    "vitc_mg": ("vitc_mg", 1),
}
# Vitamin D is the sum of D2 and D3. INDB has no vitamin B12 or water, so those stay unknown.

DRINK_UNITS = {"tea cup", "glass", "tall glass"}
DRINK_WORDS = re.compile(
    r"\b(tea|chai|coffee|juice|lassi|shake|smoothie|sherbet|sharbat|nog|punch|chaas|"
    r"buttermilk|cooler|lemonade|nimbu pani|kehwa|kahwa|drink|thandai|canjee)\b",
    re.I,
)
NOT_DRINK_WORDS = re.compile(
    r"\b(biscuit|cake|cookies?|ice cream|pudding|custard|alaska|drops|jamun|soup|fish|"
    r"cornflakes|mashed)\b",
    re.I,
)
BOWL_UNITS = {"bowl", "small bowl", "curry bowl", "katori"}
ROTI_UNITS = {"roti", "chapati", "phulka"}


def sig(x, digits=4):
    if x == 0:
        return 0
    return float(f"{x:.{digits}g}")


def split_name(raw):
    """'Fish curry (Machli curry)' -> ('Fish curry', ['Machli curry']).
    Slashes inside the parentheses give more aliases: 'Poha/Chivda'."""
    raw = re.sub(r"\s+", " ", raw).strip()
    aliases = []
    for group in re.findall(r"\(([^)]*)\)", raw):
        for part in group.split("/"):
            part = part.strip()
            if part and part.lower() not in {"toasted", "steamed", "indian style", "english style"}:
                aliases.append(part)
    name = re.sub(r"\s*\([^)]*\)", "", raw).strip() or raw
    if "/" in name:
        # 'Chapati/Roti' -> 'Chapati' with alias 'Roti'
        parts = [p.strip() for p in name.split("/")]
        name = parts[0]
        aliases.extend(parts[1:])
    seen, unique = set(), []
    for a in aliases:
        if a.lower() not in seen and a.lower() != name.lower():
            seen.add(a.lower())
            unique.append(a)
    return name, unique


def serving_grams(row, col):
    """INDB gives nutrients per 100 g and per serving; their ratio is the serving weight."""
    for n in ("energy_kcal", "carb_g", "protein_g", "fat_g", "sodium_mg", "potassium_mg"):
        per100 = row[col[n]]
        per_serving = row[col["unit_serving_" + n]]
        if per100 and per_serving and per100 > 0:
            return per_serving / per100 * 100
    return None


def main(src, dst):
    ws = openpyxl.load_workbook(src, read_only=True).active
    rows = list(ws.iter_rows(values_only=True))
    col = {h: i for i, h in enumerate(rows[0])}
    foods = []
    for row in rows[1:]:
        code = row[col["food_code"]]
        if not code:
            continue
        name, aliases = split_name(row[col["food_name"]])
        unit = (row[col["servings_unit"]] or "").strip().lower()
        is_drink = (unit in DRINK_UNITS or bool(DRINK_WORDS.search(name))) and not NOT_DRINK_WORDS.search(name)

        per100 = {}
        for src_code, (app_code, mult) in NUTRIENTS.items():
            v = row[col[src_code]]
            if v is not None:
                per100[app_code] = sig(v * mult)
        per100["vitd_ug"] = sig((row[col["vitd2_ug"]] or 0) + (row[col["vitd3_ug"]] or 0))

        portions = []
        grams = serving_grams(row, col)
        if unit and grams:
            g = round(grams, 1)
            if unit in ROTI_UNITS:
                portions.append({"unit": "ROTI", "grams": g, "label": "roti"})
            elif unit == "piece":
                portions.append({"unit": "PIECE", "grams": g})
            elif unit == "plate":
                portions.append({"unit": "PLATE", "grams": g})
            elif unit == "tablespoon":
                portions.append({"unit": "TABLESPOON", "grams": g})
            elif unit == "glass":
                portions.append({"unit": "GLASS", "grams": g})
            else:
                portions.append({"unit": "SERVING", "grams": g, "label": unit})
            if unit in BOWL_UNITS:
                portions.append({"unit": "KATORI", "grams": 150.0})
        if is_drink and unit not in {"glass"}:
            portions.append({"unit": "GLASS", "grams": 250.0})
        portions.append({"unit": "ML" if is_drink else "GRAM", "grams": 1.0})

        foods.append({
            "code": code,
            "name": name,
            "aliases": aliases,
            "kind": "DRINK" if is_drink else "FOOD",
            "source": "INDB",
            "portions": portions,
            "per100g": per100,
        })

    out = {
        "version": 1,
        "source": "INDB",
        "attribution": "Indian Nutrient Databank (INDB), Vignesh et al., Current Developments in "
                       "Nutrition 2024; built on ICMR-NIN IFCT 2017.",
        "foods": foods,
    }
    with open(dst, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    drinks = sum(1 for x in foods if x["kind"] == "DRINK")
    print(f"wrote {len(foods)} foods ({drinks} drinks) to {dst}")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
