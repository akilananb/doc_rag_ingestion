from __future__ import annotations

import logging

log = logging.getLogger(__name__)

# Rule-based geo list — extend as needed
KNOWN_GEOS: list[str] = [
    "Americas",
    "Europe",
    "Asia Pacific",
    "United States",
    "India",
    "China",
    "Singapore",
]

# spaCy is optional — install via: uv sync --extra geo-nlp
try:
    import spacy

    _nlp = spacy.load("en_core_web_sm")
    _HAS_SPACY = True
    log.debug("spaCy NLP geo extraction enabled")
except Exception:
    _nlp = None
    _HAS_SPACY = False
    log.debug("spaCy not available — rule-based geo extraction only")


def extract_geo(text: str) -> list[str]:
    """
    Return a sorted, deduplicated list of geo entities found in *text*.

    Uses rule-based matching against KNOWN_GEOS first.
    If spaCy is installed (extra: geo-nlp), also runs NER for GPE/LOC entities.
    """
    found: set[str] = set()

    for geo in KNOWN_GEOS:
        if geo.lower() in text.lower():
            found.add(geo)

    if _HAS_SPACY and _nlp is not None:
        # Cap input to avoid processing enormous strings through NLP
        doc = _nlp(text[:10_000])
        for ent in doc.ents:
            if ent.label_ in ("GPE", "LOC"):
                found.add(ent.text)

    return sorted(found)
