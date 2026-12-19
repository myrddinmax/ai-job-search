import json
import os
from pathlib import Path

import pytest

from vozforense import core


def test_audit_log_detects_tampering(tmp_path):
    log = core.AuditLog(tmp_path / "a.jsonl")
    log.write("x", a=1)
    log.write("y", b=2)
    assert log.verify()
    lines = (tmp_path / "a.jsonl").read_text().splitlines()
    e = json.loads(lines[0]); e["details"]["a"] = 999
    lines[0] = json.dumps(e)
    (tmp_path / "a.jsonl").write_text("\n".join(lines) + "\n")
    assert not log.verify()


def test_sha256(tmp_path):
    p = tmp_path / "f"; p.write_bytes(b"abc")
    assert core.sha256_file(p) == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"


def test_settings_change_requires_reason_and_is_logged(tmp_path, monkeypatch):
    monkeypatch.setenv("VOZFORENSE_DATA", str(tmp_path))
    from vozforense import cases
    st = cases.Store(tmp_path)
    cid = st.create_case("1", "t", "c", "p", "m", "")
    with pytest.raises(ValueError):
        st.change_setting(cid, "min_snr_block_db", 3.0, "")
    st.change_setting(cid, "min_snr_block_db", 3.0, "audio telefónico")
    assert st.settings(cid)["min_snr_block_db"] == 3.0
    assert st.setting_deviations(cid)[0]["reason"] == "audio telefónico"
    assert any(e["operation"] == "settings.change" for e in st.log.entries())


def test_quality_gate_blocks_short(tmp_path):
    import numpy as np
    x = np.zeros(core.SR * 5, dtype=np.float32)
    q = core.quality(x, [core.Segment(1.0, 2.0)], core.DEFAULT_GATE)
    assert q.blocking
