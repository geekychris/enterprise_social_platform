"""SOCENT-1: the shipped default config must not enable the debug auth bypass.

Stdlib-only so it runs without a JDK. Mirrors DefaultAuthBypassTest (Java).
Reads the top-level (default-profile) `social.auth.debug-bypass` and
`social.jwt.secret` from social-app's application.yml.
"""
import re
import unittest
from pathlib import Path

YML = Path(__file__).resolve().parents[2] / "social-platform/social-app/src/main/resources/application.yml"


def default_profile_doc():
    # Only the first YAML document is the default profile.
    return re.split(r"^---\s*$", YML.read_text(), flags=re.M)[0]


def social_value(section, key):
    doc = default_profile_doc()
    m = re.search(r"^social:\s*\n((?:[ \t]+.*\n|\n)*)", doc, flags=re.M)
    block = m.group(1)
    s = re.search(rf"^  {section}:\s*\n((?:    .*\n|\n)*)", block, flags=re.M)
    v = re.search(rf"^    {key}:\s*(\S.*?)\s*$", s.group(1), flags=re.M)
    return v.group(1) if v else None


class DefaultAuthConfig(unittest.TestCase):
    def test_debug_bypass_is_off_by_default(self):
        self.assertIn(social_value("auth", "debug-bypass"), (None, "false", "${SOCIAL_AUTH_DEBUG_BYPASS:false}"),
                      "default profile enables the X-Debug-User-Id auth bypass")

    def test_jwt_secret_has_no_committed_default(self):
        v = social_value("jwt", "secret")
        self.assertTrue(v is None or re.fullmatch(r"\$\{[A-Z_]+\}", v),
                        "social.jwt.secret is a literal committed in application.yml")


if __name__ == "__main__":
    unittest.main()
