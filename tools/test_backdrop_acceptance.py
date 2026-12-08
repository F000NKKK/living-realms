"""Synthetic evidence only: no Minecraft client or GPU is started."""
import contextlib
import io
from pathlib import Path
import tempfile
import unittest

from backdrop_acceptance import MAX_BYTES, MAX_LINE, Evidence, analyze, main


def event(kind, reserved, peak, count, renderer):
    return (f"[Render thread/INFO]: Backdrop targets {kind} [LRMS reservedBytes={reserved}, "
            f"peakBytes={peak}, activeReservations={count}, rendererReservedBytes={renderer}]\n")


ALLOC = event("allocated", 108, 108, 1, 108)
RETIRE = event("retired", 0, 108, 0, 0)


class BackdropAcceptanceTest(unittest.TestCase):
    def test_multiple_balanced_cycles_and_peak(self):
        self.assertEqual(Evidence(2, 216), analyze([
            "ordinary log\n", ALLOC, RETIRE,
            "Backdrop chain unavailable or differs from packaged configuration\n",
            event("allocated", 216, 216, 1, 216),
            event("retired", 0, 216, 0, 0),
        ], 2))
        self.assertEqual(Evidence(1, MAX_BYTES), analyze([
            event("allocated", MAX_BYTES, MAX_BYTES, 1, MAX_BYTES),
            event("retired", 0, MAX_BYTES, 0, 0),
        ]))

    def test_empty_incomplete_and_duplicate_sequences_fail(self):
        for records in ([], [ALLOC], [RETIRE], [ALLOC, ALLOC, RETIRE],
                        [ALLOC, RETIRE, RETIRE], [ALLOC, RETIRE.rstrip()],
                        [ALLOC, RETIRE.rstrip() + " extra\n"]):
            with self.subTest(records=records), self.assertRaises(ValueError):
                analyze(records)
        with self.assertRaises(ValueError):
            analyze([ALLOC, RETIRE], 2)
        with self.assertRaises(ValueError):
            analyze([ALLOC, RETIRE], 0)

    def test_invalid_budget_values_fail(self):
        for record in (event("allocated", 0, 108, 1, 0),
                       event("allocated", 108, 108, 2, 108),
                       event("allocated", 108, 108, 1, 107),
                       event("allocated", 109, 108, 1, 109),
                       event("allocated", MAX_BYTES + 1, MAX_BYTES + 1, 1, MAX_BYTES + 1)):
            with self.subTest(record=record), self.assertRaises(ValueError):
                analyze([record, RETIRE])
        for record in (event("retired", 1, 108, 0, 0),
                       event("retired", 0, 108, 1, 0),
                       event("retired", 0, 108, 0, 1),
                       event("retired", 0, 107, 0, 0)):
            with self.subTest(record=record), self.assertRaises(ValueError):
                analyze([ALLOC, record])

    def test_uncertain_shutdown_and_render_failure_never_pass(self):
        for warning in ("Backdrop disabled after render failure",
                        "Backdrop shutdown fence timed out",
                        "Backdrop shutdown could not confirm resource release"):
            with self.subTest(warning=warning), self.assertRaises(ValueError):
                analyze([ALLOC, RETIRE, warning + "\n"])
        with self.assertRaises(ValueError):
            analyze(["x" * (MAX_LINE + 1), ALLOC, RETIRE])

    def test_cli_exit_codes_and_bounded_reads(self):
        with tempfile.TemporaryDirectory() as directory:
            log = Path(directory) / "latest.log"
            log.write_text(ALLOC + RETIRE, encoding="utf-8")
            output = io.StringIO()
            with contextlib.redirect_stdout(output):
                self.assertEqual(0, main([str(log)]))
            self.assertIn("cycles=1", output.getvalue())
            self.assertIn("Physical VRAM", output.getvalue())
            with contextlib.redirect_stderr(io.StringIO()):
                self.assertEqual(1, main([str(log), "--minimum-cycles", "2"]))
                log.write_text("x" * (MAX_LINE + 1), encoding="utf-8")
                self.assertEqual(1, main([str(log)]))
                self.assertEqual(1, main([str(log.with_name("missing"))]))


if __name__ == "__main__":
    unittest.main()
