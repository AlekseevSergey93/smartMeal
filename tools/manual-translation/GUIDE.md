# Recipe translation RU → EN: rules

Input: JSON array of recipes `{id, title, description, steps: [{id, n, text}]}` (steps may be null).
Output: JSON array, same order, same ids: `{id, title, description, steps: [{id, text}]}`.
- Every step id from the input must be present exactly once, same order. `description: null` stays null.
- Output valid UTF-8 JSON only (write with a Python script via json.dump(ensure_ascii=False)), no comments.

Style
- Natural, concise American-neutral culinary English, imperative mood in steps ("Boil the potatoes…").
- Translate meaning, not word by word; do not add or drop information, tips or warnings.
- Titles: Title Case is NOT used; capitalize only the first word and proper nouns ("Sardinian ravioli culurgiones").
  Keep dish names in quotes as a transliterated/original name where it is a proper dish name, e.g. «Кулурджонес» → "Culurgiones"; well-known dishes use the established English name (борщ → borscht, сырники → syrniki, плов → plov, пельмени → pelmeni, шарлотка → charlotka apple cake, оливье → Olivier salad, винегрет → vinegret beet salad).
- Russian guillemets «» → straight double quotes "".
- No Cyrillic in the output.

Numbers and units (must be preserved exactly; every number in the source appears in the translation)
- Keep metric units and °C. Do not convert to imperial.
- г/гр → g, кг → kg, мл → ml, л → l, см → cm, мм → mm
- Temperature: °С / "градусов" / "гр" in an oven, air fryer or water context is always °C: "при 180 градусах" → "at 180°C". Never write "180 degrees".
- ст. л. / столовая ложка → tbsp; ч. л. / чайная ложка → tsp; стакан → cup (keep the number)
- мин/минут → min or minutes (prefer "minutes" in prose); ч/час → hour(s); сек → seconds
- Ranges "25–30" keep the en dash: "25–30 minutes". Decimal comma "0,5" → "0.5" (counts as the same number).
- "по вкусу" → "to taste"; "щепотка" → "a pinch"; "зубчик чеснока" → "garlic clove".

Terminology
- ПП / правильное питание → "healthy" (e.g. ПП-тирамису → healthy tiramisu); it never means high-protein.
- Egg categories С0/С1/С2 → "large (C0)", "medium (C1)", "small (C2)" only if the source names the category; otherwise just "egg".
- сотейник → saucepan; сковорода → frying pan; кастрюля → pot; духовка → oven; противень → baking sheet;
  форма для запекания → baking dish; миска → bowl; венчик → whisk; блендер → blender; пищевая плёнка → plastic wrap;
  пергамент → parchment paper; дуршлаг → colander.
- обжарить → fry / sauté (lightly, with stirring); тушить → simmer / stew; запекать → bake / roast (meat, vegetables);
  отварить → boil; бланшировать → blanch; пассеровать → sauté until soft; взбить → whisk / beat.
- сметана → sour cream; творог → tvorog (farmer's cheese) at first mention, then tvorog; кефир → kefir;
  ряженка → ryazhenka (baked fermented milk); гречка → buckwheat; сало → salo (cured pork fat); укроп → dill.

Source typos (second output file)
- Translate a typo by its obvious intended meaning, never transliterate it.
- Also list every clear typo of the Russian source in a separate JSON array (empty if none), written like the translation:
  `{"id": "<recipe id>", "field": "title" | "description" | "step:N", "old": "<fragment>", "new": "<fragment>"}`.
  - Fix only clear typos: misspelled words, swapped/missing/extra letters, doubled words ("на на"), merged words,
    Latin look-alike letters in Cyrillic words, HTML entities (&#176; → °). Do not touch style, punctuation, ё/е,
    single/double н, grammar slips, numbers, facts, names, rare but real words. If unsure, skip.
  - "old" is a short exact fragment occurring exactly once in the CURRENT field text; "new" must not contain "old";
    digits stay identical. Several fixes of one field apply in order.
  - Validate: `python3 translate.py fixes-check SRC.json FIXES.json`.
- After the round's `sql` is applied, `translate.py pairs 3000 PAIRS.json` and
  `translate.py fixes-apply PAIRS.json FIXES.json OUT.sql` append the fixes to
  application/src/main/resources/recipe-text-fixes.tsv and write the local SQL (RU fixes + cache rows for the corrected
  texts). The importer applies the same file on every PARSE/REPARSE; `bundle` carries it to prod.
