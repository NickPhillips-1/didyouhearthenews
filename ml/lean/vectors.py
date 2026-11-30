"""TF-IDF on headlines, then a mean vector per window. No outlet fields."""

from __future__ import annotations

from typing import Any

import numpy as np
from sklearn.feature_extraction.text import TfidfVectorizer

from lean.data import CLASS_ORDER, CLASSES, articles_of

TOKEN_PATTERN = r"(?u)\b[a-zA-Z][a-zA-Z]+\b"


def new_vectorizer() -> TfidfVectorizer:
    return TfidfVectorizer(lowercase=True, token_pattern=TOKEN_PATTERN, min_df=1)


def headline_texts(samples: list[dict[str, Any]]) -> list[str]:
    """The only strings the vectorizer is allowed to see."""
    texts: list[str] = []
    for sample in samples:
        for article in articles_of(sample):
            headline = article.get("headline")
            if headline is None:
                continue
            texts.append(str(headline))
    return texts


def fit_vectorizer(samples: list[dict[str, Any]]) -> TfidfVectorizer:
    texts = headline_texts(samples)
    if not texts:
        raise ValueError("no training headlines to fit TF-IDF")
    vectorizer = new_vectorizer()
    vectorizer.fit(texts)
    return vectorizer


def _mean_vector(vectorizer: TfidfVectorizer, headlines: list[str]) -> np.ndarray:
    width = len(vectorizer.get_feature_names_out())
    if not headlines:
        return np.zeros(width, dtype=float)
    matrix = vectorizer.transform(headlines)
    mean = np.asarray(matrix.mean(axis=0)).reshape(-1)
    return np.asarray(mean, dtype=float)


def averaged_matrix(vectorizer: TfidfVectorizer, samples: list[dict[str, Any]]) -> np.ndarray:
    rows = [
        _mean_vector(
            vectorizer,
            [str(article.get("headline") or "") for article in articles_of(sample)],
        )
        for sample in samples
    ]
    if not rows:
        width = len(vectorizer.get_feature_names_out())
        return np.zeros((0, width), dtype=float)
    return np.vstack(rows)


def class_names(classifier: Any) -> list[str]:
    return [str(name) for name in classifier.classes_]


def aligned_proba(classifier: Any, matrix: np.ndarray) -> np.ndarray:
    """Map predict_proba columns onto LEFT, LEAN_LEFT, CENTER, LEAN_RIGHT, RIGHT."""
    if matrix.shape[0] == 0:
        return np.zeros((0, len(CLASSES)), dtype=float)
    raw = classifier.predict_proba(matrix)
    full = np.zeros((matrix.shape[0], len(CLASSES)), dtype=float)
    for column, name in enumerate(class_names(classifier)):
        index = CLASS_ORDER.get(name)
        if index is None:
            continue
        full[:, index] = raw[:, column]
    return full


def _coef_row(classifier: Any, class_name: str) -> np.ndarray | None:
    names = class_names(classifier)
    if class_name not in names:
        return None
    return np.asarray(classifier.coef_[names.index(class_name)], dtype=float)


def headline_vector(vectorizer: TfidfVectorizer, headline: str) -> np.ndarray:
    return _mean_vector(vectorizer, [headline])


def top_tokens(
    vectorizer: TfidfVectorizer,
    classifier: Any,
    window_vector: np.ndarray,
    class_name: str,
    k: int = 5,
) -> list[str]:
    """Highest positive class weights on the averaged headline vector."""
    coef = _coef_row(classifier, class_name)
    if coef is None:
        return []
    names = vectorizer.get_feature_names_out()
    contribution = coef * window_vector
    tokens: list[str] = []
    for index in np.argsort(contribution)[::-1]:
        if contribution[index] <= 0:
            break
        tokens.append(str(names[index]))
        if len(tokens) >= k:
            break
    return tokens


def why_text(tokens: list[str]) -> str:
    listed = ", ".join(tokens) if tokens else "(none)"
    return f"Highest-weight tokens on the averaged headline vector: {listed}"


def evidence_for(
    vectorizer: TfidfVectorizer,
    classifier: Any,
    articles: list[dict[str, Any]],
    class_name: str,
    k: int = 2,
) -> list[dict[str, Any]]:
    """Two snapshot headlines with the strongest weight toward the predicted class."""
    coef = _coef_row(classifier, class_name)
    if coef is None:
        return []
    scored: list[tuple[float, str, dict[str, Any]]] = []
    for article in articles:
        headline = str(article.get("headline") or "")
        vector = headline_vector(vectorizer, headline)
        score = float(coef @ vector)
        scored.append((score, str(article.get("articleKey")), article))
    scored.sort(key=lambda item: (-item[0], item[1]))
    picked: list[dict[str, Any]] = []
    seen: set[Any] = set()
    for _, _, article in scored:
        key = article.get("articleKey")
        if key in seen:
            continue
        seen.add(key)
        picked.append({"articleKey": key, "headline": article.get("headline")})
        if len(picked) >= k:
            break
    return picked


def opposing_headline(
    vectorizer: TfidfVectorizer,
    classifier: Any,
    articles: list[dict[str, Any]],
    predicted: str,
) -> str | None:
    """Snapshot headline with the strongest weight toward a different class."""
    best_score: float | None = None
    best_headline: str | None = None
    for article in articles:
        headline = str(article.get("headline") or "")
        vector = headline_vector(vectorizer, headline)
        for name in class_names(classifier):
            if name == predicted:
                continue
            coef = _coef_row(classifier, name)
            if coef is None:
                continue
            score = float(coef @ vector)
            if best_score is None or score > best_score:
                best_score = score
                stored = article.get("headline")
                best_headline = stored if isinstance(stored, str) else headline
    return best_headline
