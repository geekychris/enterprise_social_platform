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

    def test_proxy_auth_env_is_off_and_secret_from_secretref(self):
        t = text("social-app.yaml")
        self.assertRegex(t, r'PROXY_AUTH_ENABLED\n\s+value: "false"')
        self.assertRegex(t, r"PROXY_AUTH_SECRET\n\s+valueFrom:\n\s+secretKeyRef:[\s\S]{0,120}optional: true")

    def test_deploy_pv_filter_matches_pvc_exactly(self):
        t = (K8S.parent / "scripts" / "deploy-mp.sh").read_text()
        self.assertIn("PersistentVolume(Claim)?", t)

    def test_deploy_has_no_tls_guard(self):
        t = (K8S.parent / "scripts" / "deploy-mp.sh").read_text()
        self.assertNotIn("ALLOW_TLS_DROP", t)
        self.assertNotIn("get ingress", t)


if __name__ == "__main__":
    unittest.main()
