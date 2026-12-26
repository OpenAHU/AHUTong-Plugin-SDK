import base64
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
import zipfile

from cryptography import x509
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import padding

import pack_ahup as pack


class PackTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.target = Path(folder.name) / 'sample.ahup'
        self.meta, self.page, self.icon, self.key, self.cert = pack.demo()

    def build(self):
        pack.build(self.target, self.meta, self.page, self.icon, self.key, self.cert)

    def test_signed_page_and_exclusive_output(self):
        self.build()
        with zipfile.ZipFile(self.target) as archive:
            self.assertEqual(set(archive.namelist()), {'manifest.json', 'icon.png', 'page.json'})
            meta = json.loads(archive.read('manifest.json'))
            self.assertEqual((meta['format'], meta['apiLevel']), (4, 2))
            self.assertEqual(archive.read('page.json'), self.page)
            self.assertEqual(archive.read('icon.png'), self.icon)
            cert = x509.load_der_x509_certificate(base64.b64decode(meta['signerCert']))
            digest = hashlib.sha256(pack.payload(meta, self.page, self.icon)).digest()
            cert.public_key().verify(base64.b64decode(meta['signature']), digest, padding.PKCS1v15(), hashes.SHA256())
        with self.assertRaises(FileExistsError):
            self.build()

    def test_page_requires_schedule_capability(self):
        self.meta['capabilities'] = []
        with self.assertRaises(ValueError):
            self.build()

    def test_page_rejects_native_permissions_and_size_overflow(self):
        self.meta['capabilities'] = ['GRADE_READ']
        with self.assertRaises(ValueError):
            self.build()
        self.meta['capabilities'] = ['SCHEDULE_READ']
        self.page = b' ' * (128 * 1024 + 1)
        with self.assertRaises(ValueError):
            self.build()

    def test_network_requires_domains(self):
        self.meta.update(entryClass='org.example.Entry', capabilities=['NETWORK'])
        with self.assertRaisesRegex(ValueError, 'domains'):
            self.build()

    def test_sample_release_has_only_plugin_classes_and_dependencies(self):
        root = Path(__file__).resolve().parents[1] / 'plugin'
        release = root / 'build/outputs/apk/release/plugin-release-unsigned.apk'
        debug = root / 'build/outputs/apk/debug/plugin-debug.apk'
        if not release.exists() or not debug.exists():
            self.skipTest('Run :plugin:assembleRelease :plugin:assembleDebug first')
        meta = json.loads((root / 'ahup/manifest.json').read_text(encoding='utf8'))
        pack.check_apk(release.read_bytes(), meta['entryClass'])
        with self.assertRaises(ValueError):
            pack.check_apk(debug.read_bytes(), meta['entryClass'])
        with self.assertRaises(ValueError):
            pack.check_apk(release.read_bytes(), 'org.example.Missing')


if __name__ == '__main__':
    unittest.main()
