"""SOCENT-4: deployable manifests are sha-tagged, bypass-free and secret-free.

Stdlib-only. Deployable set = what scripts/deploy-mp.sh applies.
"""
import re
import unittest
from pathlib import Path

K8S = Path(__file__).resolve().parents[2] / "k8s"
DEPLOYED = ["social-app.yaml", "frontend.yaml", "ws-gateway.yaml", "ingress.yaml"]


def text(name):
    return (K8S / name).read_text()


class Manifests(unittest.TestCase):
    def test_images_use_sha_placeholder(self):
        for f in ["social-app.yaml", "frontend.yaml", "ws-gateway.yaml"]:
            imgs = re.findall(r"^\s*image:\s*(\S+)", text(f), flags=re.M)
            self.assertTrue(imgs, f)
            for i in imgs:
                self.assertRegex(i, r"^localhost:32000/worksphere/[a-z-]+:GIT_SHA$", f)

    def test_no_latest_or_never_in_deployed(self):
        for f in DEPLOYED:
            t = text(f)
            self.assertNotRegex(t, r"image:\s*\S+:latest", f)
            self.assertNotIn("imagePullPolicy: Never", t, f)

    def test_no_debug_bypass(self):
        for f in DEPLOYED:
            t = text(f)
            self.assertNotRegex(t, r"SOCIAL_AUTH_DEBUG_BYPASS[\s\S]{0,40}true", f)

    def test_no_secret_objects_in_git(self):
        for f in DEPLOYED:
            self.assertNotRegex(text(f), r"^kind:\s*Secret", f)
        self.assertFalse((K8S / "secrets.yaml").exists())

    def test_ingress_host_and_routes(self):
        t = text("ingress.yaml")
        self.assertIn("ingressClassName: public", t)
        self.assertIn("host: esp.hitorro.com", t)
        for p in ["/oauth2", "/login/oauth2", "/ws", "/api", "/graphql", "/uploads"]:
            self.assertRegex(t, rf"path:\s*{re.escape(p)}\s*\n", p)
        self.assertRegex(t, r"path:\s*/\s*\n\s*pathType: Prefix\n\s*backend:\n\s*service:\n\s*name: frontend")

    def test_deploy_guards_live_tls(self):
        t = (K8S.parent / "scripts" / "deploy-mp.sh").read_text()
        self.assertIn("spec.tls", t)
        self.assertIn("ALLOW_TLS_DROP", t)

    def test_deploy_pv_filter_matches_pvc_exactly(self):
        t = (K8S.parent / "scripts" / "deploy-mp.sh").read_text()
        self.assertIn("PersistentVolume(Claim)?", t)


if __name__ == "__main__":
    unittest.main()
