"""Tests escritos antes de la implementación del núcleo estadístico (valores de referencia conocidos)."""
import math

import numpy as np
import pytest

from vozforense import stats


def test_cllr_neutral_system_is_one():
    tar = np.zeros(50)
    non = np.zeros(70)
    assert stats.cllr(tar, non) == pytest.approx(1.0)


def test_cllr_known_value():
    # LR=10 para el target, LR=0.1 para el no-target -> Cllr = log2(1.1)
    tar = np.array([math.log(10)])
    non = np.array([math.log(0.1)])
    assert stats.cllr(tar, non) == pytest.approx(math.log2(1.1))


def test_cllr_min_perfect_separation_is_zero():
    tar = np.array([3.0, 4.0, 5.0])
    non = np.array([-1.0, 0.0, 1.0, 2.0])
    assert stats.cllr_min(tar, non) == pytest.approx(0.0, abs=1e-9)


def test_cllr_min_not_greater_than_cllr():
    rng = np.random.default_rng(0)
    tar = rng.normal(2, 1, 400)
    non = rng.normal(-2, 1, 900)
    assert stats.cllr_min(tar, non) <= stats.cllr(tar, non) + 1e-12


def test_eer_perfect_and_random():
    assert stats.eer(np.array([2.0, 3.0]), np.array([0.0, 1.0])) == pytest.approx(0.0)
    rng = np.random.default_rng(1)
    s = rng.normal(0, 1, 20000)
    e = stats.eer(s[:10000], s[10000:])
    assert e == pytest.approx(0.5, abs=0.02)


def test_eer_gaussian_known():
    # tar~N(1,1), non~N(-1,1): EER = Phi(-1) = 0.1587
    rng = np.random.default_rng(2)
    tar = rng.normal(1, 1, 200000)
    non = rng.normal(-1, 1, 200000)
    assert stats.eer(tar, non) == pytest.approx(0.1587, abs=0.005)


def test_logistic_calibration_recovers_true_llr():
    # tar~N(1,1), non~N(-1,1)  => llr(s) = 2*s exactamente
    rng = np.random.default_rng(3)
    tar = rng.normal(1, 1, 50000)
    non = rng.normal(-1, 1, 50000)
    a, b = stats.fit_logistic_calibration(tar, non)
    assert a == pytest.approx(2.0, abs=0.05)
    assert b == pytest.approx(0.0, abs=0.05)


def test_logistic_calibration_is_prior_independent_of_class_sizes():
    rng = np.random.default_rng(4)
    tar = rng.normal(1, 1, 5000)
    non = rng.normal(-1, 1, 50000)
    a, b = stats.fit_logistic_calibration(tar, non)
    assert a == pytest.approx(2.0, abs=0.1)
    assert b == pytest.approx(0.0, abs=0.1)


def test_calibrated_cllr_close_to_min():
    rng = np.random.default_rng(5)
    tar = rng.normal(3, 1, 3000) * 0.3 + 1
    non = rng.normal(-1, 1, 3000) * 0.3 + 1
    a, b = stats.fit_logistic_calibration(tar, non)
    c = stats.cllr(a * tar + b, a * non + b)
    assert c - stats.cllr_min(tar, non) < 0.02


@pytest.mark.parametrize(
    "log10lr,expected",
    [
        (0.5, "débil"),
        (1.5, "moderado"),
        (2.5, "moderadamente fuerte"),
        (3.5, "fuerte"),
        (5.0, "muy fuerte"),
        (6.5, "extremadamente fuerte"),
        (-1.5, "moderado"),
    ],
)
def test_verbal_scale(log10lr, expected):
    v = stats.verbal_scale(log10lr)
    assert expected in v
    if log10lr < 0:
        assert "Hd" in v
    else:
        assert "Hp" in v


def test_verbal_scale_neutral():
    assert "no aporta" in stats.verbal_scale(0.0)


def test_lr_bounds_cap():
    lo, hi = stats.empirical_bounds(n_tar=100, n_non=10000)
    assert hi == pytest.approx(4.0)
    assert lo == pytest.approx(-2.0)
    assert stats.cap(7.0, lo, hi) == hi
    assert stats.cap(-9.0, lo, hi) == lo
    assert stats.cap(1.0, lo, hi) == 1.0


def test_tippett_curves_monotone():
    rng = np.random.default_rng(6)
    x, pt, pn = stats.tippett(rng.normal(1, 1, 100), rng.normal(-1, 1, 100))
    assert np.all(np.diff(pt) <= 1e-12) and np.all(np.diff(pn) <= 1e-12)


def test_det_points_range():
    rng = np.random.default_rng(7)
    pmiss, pfa = stats.det_points(rng.normal(1, 1, 100), rng.normal(-1, 1, 100))
    assert pmiss.min() >= 0 and pmiss.max() <= 1 and pfa.min() >= 0 and pfa.max() <= 1


def test_as_norm():
    cohort = np.eye(4)
    e = np.array([1.0, 0, 0, 0])
    t = np.array([0, 1.0, 0, 0])
    s = stats.as_norm(0.5, e, t, cohort, top_k=4)
    assert np.isfinite(s)
