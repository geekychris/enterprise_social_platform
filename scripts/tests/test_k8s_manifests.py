"""SOCENT-4: deployable manifests are sha-tagged, bypass-free and secret-free.

Stdlib-only. Deployable set = what scripts/deploy-mp.sh applies.
"""
import re
import unittest
from pathlib import Path

K8S = Path(__file__).resolve().parents[2] / "k8s"
DEPLOYED = ["social-app.yaml", "frontend.yaml", "ws-gateway.yaml"]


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

    def test_no_mp_ingress_for_esp(self):
        t = text("ingress.yaml")
        self.assertNotIn("esp.hitorro.com", t)
        self.assertNotIn("ingressClassName", t)
        self.assertNotRegex(t, r"^\s*tls:", "TLS ends at the cloud-stack proxy")
        self.assertNotIn("ingress.yaml", (K8S.parent / "scripts" / "deploy-mp.sh").read_text().split("render()")[1])

    def test_nodeports_only_existing_ones(self):
        ports = set()
        for f in K8S.glob("*.yaml"):
            ports.update(re.findall(r"nodePort:\s*(\d+)", f.read_text()))
        self.assertEqual(ports, {"30002", "30080"})

    def test_no_proxy_identity_trust(self):
        # Identity comes only from the app's own OIDC sign-in; X-Cloudstack-* headers are never read.
        self.assertNotIn("PROXY_AUTH", text("social-app.yaml"))
        src = K8S.parent / "social-platform" / "social-app" / "src" / "main"
        for f in src.rglob("*"):
            if f.is_file() and f.suffix in (".java", ".yml", ".yaml", ".properties"):
                self.assertNotIn("x-cloudstack", f.read_text().lower(), str(f))

    def test_oidc_redirect_pinned_and_cookie_secure(self):
        t = text("social-app.yaml")
        self.assertRegex(t, r'OIDC_REDIRECT_URI\n\s+value: "https://esp\.hitorro\.com/login/oauth2/code/hitorro"')
        self.assertRegex(t, r'SESSION_COOKIE_SECURE\n\s+value: "true"')
        reg = (K8S.parent / "scripts" / "register-access-app.sh").read_text()
        self.assertIn('REGISTRATION_ID:-hitorro', reg)
        self.assertIn('APP_HOST:-esp.hitorro.com', reg)

    def test_frontend_is_the_single_upstream_with_local_policy(self):
        t = text("frontend.yaml")
        self.assertIn("nodePort: 30080", t)
        self.assertIn("externalTrafficPolicy: Local", t)

    def test_deploy_pv_filter_matches_pvc_exactly(self):
        t = (K8S.parent / "scripts" / "deploy-mp.sh").read_text()
        self.assertIn("PersistentVolume(Claim)?", t)

    def test_deploy_has_no_tls_guard(self):
        t = (K8S.parent / "scripts" / "deploy-mp.sh").read_text()
        self.assertNotIn("ALLOW_TLS_DROP", t)
        self.assertNotIn("get ingress", t)


if __name__ == "__main__":
    unittest.main()
