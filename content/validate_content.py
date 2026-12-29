#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Structural & traceability checks for content/content.json. Exits non-zero on error.

Run: python3 content/validate_content.py
"""
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
data = json.load(open(os.path.join(HERE, "content.json"), encoding="utf-8"))
errors, warnings = [], []


def check(cond, msg):
    if not cond:
        errors.append(msg)


meta = data.get("meta", {})
sources = {s["title"] for s in meta.get("sources", [])}
check(meta.get("disclaimer"), "meta.disclaimer missing")
check(meta.get("review", {}).get("status"), "meta.review.status missing")

conditions = data.get("conditions", [])
foods = data.get("foods", [])
drugs = data.get("drugs", [])
interactions = data.get("interactions", [])
followups = data.get("followupTemplates", [])

check(len(conditions) == 8, f"expected 8 conditions, got {len(conditions)}")
check(250 <= len(foods) <= 300, f"foods target 250-300, got {len(foods)}")
check(120 <= len(drugs) <= 150, f"drugs target 120-150, got {len(drugs)}")
check(40 <= len(interactions) <= 80, f"interactions target 40-80, got {len(interactions)}")
check(15 <= len(followups) <= 25, f"followup templates target 15-25, got {len(followups)}")
check(sum(len(c.get("rules", [])) for c in conditions) >= 48, "diet rules fewer than 48")

TAGS = {"LOW_GI", "HIGH_GI", "HIGH_K", "HIGH_PURINE", "HIGH_NA", "HIGH_CA", "HIGH_FAT",
        "HIGH_FIBER", "HIGH_VITK", "HIGH_PHOS", "HIGH_OXALATE"}
seen = set()
for f in foods:
    for k in ("id", "name", "pinyin", "initials", "category", "serving", "preparation", "source"):
        check(f.get(k) not in (None, ""), f"food {f.get('name')} missing {k}")
    check(f["name"] not in seen, f"duplicate food name {f['name']}")
    seen.add(f["name"])
    for t in f.get("tags", []):
        check(t in TAGS, f"food {f['name']} has unknown tag {t}")
    check(re.fullmatch(r"[a-z]+", f.get("pinyin", "")) is not None, f"food {f['name']} pinyin should be ascii letters: {f.get('pinyin')}")
    check(f.get("source") in sources, f"food {f['name']} source not declared: {f.get('source')}")

seen_drugs = set()
for d in drugs:
    for k in ("name", "category", "uses", "sideEffects", "cautions", "source"):
        check(d.get(k) not in (None, ""), f"drug {d.get('name')} missing {k}")
    check(d["name"] not in seen_drugs, f"duplicate drug {d['name']}")
    seen_drugs.add(d["name"])

for i in interactions:
    for k in ("drugKeyword", "foodKeyword", "severity", "advice", "source"):
        check(i.get(k) not in (None, ""), f"interaction {i.get('drugKeyword')} missing {k}")
    check(i.get("severity") in ("low", "moderate", "high"), f"interaction {i.get('drugKeyword')} bad severity {i.get('severity')}")

for c in conditions:
    check(len(c.get("rules", [])) >= 6, f"condition {c.get('code')} has fewer than 6 rules")
    for r in c.get("rules", []):
        check(r.get("level") in ("RECOMMEND", "LIMIT", "AVOID"), f"rule {r.get('title')} bad level")
        check(r.get("source") in sources, f"rule {r.get('title')} source not declared")
        check(r.get("content"), f"rule {r.get('title')} empty content")

for t in data.get("mealTemplates", []):
    code = t.get("condition")
    check(any(c["code"] == code for c in conditions), f"meal template for unknown condition {code}")
    for k in ("breakfast", "lunch", "dinner"):
        check(t.get(k), f"meal template {code} missing {k}")

for f in followups:
    check(f.get("title") and f.get("dept"), f"followup template missing title/dept: {f}")

print(f"conditions={len(conditions)} rules={sum(len(c['rules']) for c in conditions)} foods={len(foods)} "
      f"drugs={len(drugs)} interactions={len(interactions)} mealTemplates={len(data.get('mealTemplates', []))} followups={len(followups)}")
if warnings:
    print("WARNINGS:", *warnings, sep="\n - ")
if errors:
    print(f"FAILED with {len(errors)} error(s):", *errors[:30], sep="\n - ")
    sys.exit(1)
print("OK: content pack passed structural, count, tag and source validation.")
