import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
from check_public_site import check_site  # noqa: E402


class PublicSiteCheckTests(unittest.TestCase):
    def test_valid_page_and_local_assets_pass(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "index.html").write_text(
                '<!doctype html><html lang="ru"><head><meta name="viewport" content="width=device-width">'
                '<meta name="description" content="Example"><title>Example</title>'
                '<link rel="stylesheet" href="site.css"></head><body><h1 id="top">Hi</h1>'
                '<img src="photo.webp" alt=""><a href="#top">Top</a></body></html>',
                encoding="utf-8",
            )
            (root / "site.css").write_text("body { background: url('photo.webp'); }", encoding="utf-8")
            (root / "photo.webp").write_bytes(b"fixture")
            self.assertEqual(check_site(root), [])

    def test_missing_local_file_alt_and_fragment_are_reported(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "index.html").write_text(
                '<!doctype html><html lang="ru"><head><meta name="viewport" content="width=device-width">'
                '<meta name="description" content="Example"><title>Example</title></head><body><h1>Hi</h1>'
                '<img src="missing.webp"><a href="#absent">Broken fragment</a>'
                '<a href="missing.html">Broken page</a></body></html>',
                encoding="utf-8",
            )
            issues = "\n".join(check_site(root))
            self.assertIn("missing alt", issues)
            self.assertIn("broken local img reference", issues)
            self.assertIn("missing fragment #absent", issues)
            self.assertIn("broken local a reference", issues)


if __name__ == "__main__":
    unittest.main()
