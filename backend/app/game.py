"""Question generation and rating maths shared by duels. Kept in step with the app's engine ranges."""
from __future__ import annotations

import random
from dataclasses import dataclass

ADD, SUB, MUL, DIV = "+", "−", "×", "÷"

_ADD_RANGES = {1: (1, 9), 2: (2, 20), 3: (10, 50), 4: (10, 99), 5: (20, 199), 6: (50, 499),
               7: (100, 999), 8: (200, 2499), 9: (500, 4999), 10: (1000, 9999)}
_FACTORS = {1: ((1, 5), (1, 5)), 2: ((2, 9), (2, 9)), 3: ((2, 12), (2, 12)), 4: ((2, 20), (2, 9)),
            5: ((11, 30), (3, 12)), 6: ((11, 50), (6, 20)), 7: ((21, 99), (6, 20)), 8: ((21, 99), (11, 30)),
            9: ((101, 300), (6, 20)), 10: ((101, 999), (11, 50))}


@dataclass(frozen=True)
class Question:
    text: str
    answer: int

    @property
    def answer_length(self) -> int:
        return len(str(self.answer))


def clamp_level(level: int) -> int:
    return max(1, min(10, level))


class QuestionStream:
    """Deterministic for a seed, so both duel players get the same questions in the same order."""

    def __init__(self, seed: int, level: int):
        self._random = random.Random(seed)
        self.level = clamp_level(level)
        self._questions: list[Question] = []

    def get(self, index: int) -> Question:
        while len(self._questions) <= index:
            self._questions.append(self._make())
        return self._questions[index]

    def _make(self) -> Question:
        r = self._random
        op = r.choice([ADD, SUB, MUL, DIV])
        if op in (ADD, SUB):
            lo, hi = _ADD_RANGES[self.level]
            a, b = r.randint(lo, hi), r.randint(lo, hi)
            if op == ADD:
                return Question(f"{a} + {b}", a + b)
            big, small = max(a, b), min(a, b)
            return Question(f"{big} − {small}", big - small)
        (alo, ahi), (blo, bhi) = _FACTORS[self.level]
        a, b = r.randint(alo, ahi), r.randint(blo, bhi)
        if op == MUL:
            return Question(f"{a} × {b}", a * b)
        return Question(f"{a * b} ÷ {b}", a)


K = 32


def expected(rating: int, opponent: int) -> float:
    return 1.0 / (1.0 + 10 ** ((opponent - rating) / 400))


def elo_update(rating: int, opponent: int, score: float) -> int:
    return max(100, round(rating + K * (score - expected(rating, opponent))))


def level_for(rating: int) -> int:
    return clamp_level((rating - 600) // 150)
