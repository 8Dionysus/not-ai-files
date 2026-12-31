import unittest,tempfile,pathlib,json,hashlib,os,subprocess,base64
from provenance_native import presentation,inspect_selected
from PIL import Image
from artifact_presentation import *
class TestPresentation(unittest.TestCase):
 def setUp(self):
  self.t=tempfile.TemporaryDirectory();self.d=pathlib.Path(self.t.name);self.f=self.d/"demo.html";self.f.write_text("<head><meta name='abyss:version' content='2.3'><meta name='abyss:kind' content='dashboard'></head><script>throw 1</script>")
 def tearDown(self):self.t.cleanup()
 def test_static_and_identity(self):
  m,a=Cache().get(self.f);self.assertEqual(m["version"],"2.3");self.assertEqual(m["kind"],"dashboard")
  self.assertEqual(a,Cache().get(self.f)[1]);self.assertNotEqual(a,fallback("different","dashboard"))
 def test_no_guess_version(self):
  p=self.d/"demo-3.4.html";p.write_text("<html>3.4</html>");self.assertNotIn("version",inspect(p))
 def test_entry_and_conflict(self):
  (self.d/"demo.artifact.json").write_text(json.dumps({"entry":"wrong.html","version":"9"}));self.assertEqual(inspect(self.f)["version"],"2.3")
  (self.d/"demo.artifact.json").write_text(json.dumps({"entry":"demo.html","version":"9"}));self.assertNotIn("version",inspect(self.f))
 def test_icon_safety_cache_invalidation(self):
  p=self.d/"icon.png";Image.new("RGBA",(16,16),(255,0,0,255)).save(p)
  side=self.d/"demo.html.artifact.json";side.write_text(json.dumps({"icon":"icon.png","artifact_id":"demo"}))
  cache=Cache();self.assertEqual(cache.get(self.f)[0]["icon"],"icon.png");a=cache.get(self.f)[1]
  Image.new("RGBA",(16,16),(0,255,0,255)).save(p);self.assertNotEqual(a,cache.get(self.f)[1])
  (self.d/"alias.png").symlink_to(p);self.assertIsNone(raster(self.f,"alias.png"));self.assertIsNone(raster(self.f,"../outside.png"))
  side.write_text(json.dumps({"icon":"https://example.com/x.png"}));self.assertNotIn("icon",inspect(self.f))
 def test_provenance_binding(self):
  p=self.d/"report.html";p.write_text("<html/>");side=self.d/"report.html.provenance.json"
  o={"schema":"abyss.signed-passport/1","observation":{"content_hash":"sha256:"+hashlib.sha256(p.read_bytes()).hexdigest(),"presentation":{"version":"v7.1","kind":"report","artifact_id":"r"}}, "signature":{}}
  side.write_text(json.dumps(o));self.assertEqual(inspect(p)["version"],"v7.1")
  p.write_text("changed");self.assertNotIn("version",inspect(p))
 def test_native_parity(self):
  cli=os.environ["NOTAI_FILES_PROVENANCE_CLI"]
  for p in (self.f,self.d/"plain.txt"):
   if not p.exists():p.write_text("plain")
   self.assertEqual(presentation(p),json.loads(subprocess.check_output([cli,"inspect",str(p)])))
 def test_missing_raster_invalidation(self):
  side=self.d/"demo.html.artifact.json";side.write_text(json.dumps({"icon":"assets/icon.png"}))
  (self.d/"assets").mkdir()
  cache=Cache();m,a=cache.get(self.f);self.assertNotIn("icon",m)
  Image.new("RGBA",(16,16),(123,22,34,255)).save(self.d/"assets/icon.png")
  m,b=cache.get(self.f);self.assertEqual(m["icon"],"assets/icon.png");self.assertNotEqual(a,b)
  (self.d/"assets/icon.png").unlink();m,c=cache.get(self.f);self.assertNotIn("icon",m);self.assertEqual(a,c)
 def test_symlink_parent_and_unsafe_path(self):
  target=self.d/"elsewhere";target.mkdir();Image.new("RGBA",(16,16)).save(target/"icon.png")
  (self.d/"alias").symlink_to(target,target_is_directory=True)
  (self.d/"demo.html.artifact.json").write_text(json.dumps({"icon":"alias/icon.png","preview":"../outside.png"}))
  self.assertNotIn("icon",inspect(self.f));self.assertNotIn("preview",inspect(self.f));self.assertIsNone(raster(self.f,"alias/icon.png"))
  p=self.d/"alias.html";p.symlink_to(self.f);self.assertEqual(inspect(p),{});self.assertEqual(inspect_selected(p)["status"],"unavailable")
 def test_legacy_explicit_but_unsupported(self):
  p=self.d/"report.html";p.write_text("<html/>");side=self.d/"report.html.provenance.json"
  side.write_text(json.dumps({"observation":{"content_hash":"sha256:"+hashlib.sha256(p.read_bytes()).hexdigest(),"presentation":{"version":"7.1"}},"signature":{}}))
  self.assertNotIn("version",inspect(p));self.assertIn("unsupported_legacy",[x["status"] for x in inspect_selected(p)["checks"]])
 def _signed(self,p,suffix=".passport.json"):
  cli=os.environ["NOTAI_FILES_PROVENANCE_CLI"];keys=self.d/"keys"
  if not keys.exists():subprocess.check_call([cli,"generate-test-key",str(keys)],stdout=subprocess.DEVNULL)
  obs=self.d/"observation.json";obs.write_text(json.dumps({"schema":"abyss.provenance/1.0","content_hash":"sha256:"+hashlib.sha256(p.read_bytes()).hexdigest(),"creator":{"provider":None,"model":None},"trust":{"signature":None},"parents":[],"presentation":{"version":"5.1","kind":"report"}}))
  env=json.loads(subprocess.check_output([cli,"sign-test",str(obs),str(keys)]))
  side=p.with_name(p.name+suffix);side.write_text(json.dumps(env))
  pub=self.d/"anchor.pem";pub.write_text(env["signature"]["public_key_pem"])
  return side,pub,env
 def test_signed_status_and_tampering(self):
  p=self.d/"report.html";p.write_text("<html/>");side,pub,env=self._signed(p)
  self.assertEqual(inspect(p)["version"],"5.1")
  self.assertIn("valid_unanchored",[x["status"] for x in inspect_selected(p)["checks"]])
  self.assertIn("verified_key_and_source",[x["status"] for x in inspect_selected(p,pub)["checks"]])
  invalid=self.d/"wrong.pem";invalid.write_text("not public");self.assertEqual(inspect_selected(p,invalid)["status"],"invalid_anchor")
  cli=os.environ["NOTAI_FILES_PROVENANCE_CLI"];keydir=self.d/"wrongkeys"
  subprocess.check_call([cli,"generate-test-key",str(keydir)],stdout=subprocess.DEVNULL)
  wrong=json.loads(subprocess.check_output([cli,"sign-test",str(self.d/"observation.json"),str(keydir)]))
  invalid.write_text(wrong["signature"]["public_key_pem"])
  self.assertIn("untrusted_key",[x["status"] for x in inspect_selected(p,invalid)["checks"]])
  sig=env["signature"]["value"];env["signature"]["value"]=("A" if sig[0]!="A" else "B")+sig[1:];side.write_text(json.dumps(env))
  self.assertIn("tampered_signature",[x["status"] for x in inspect_selected(p,pub)["checks"]])
  # Native per-row metadata is declared, not a trust validation. Explicit inspection detects signature failure.
  env["signature"]["value"]=sig;side.write_text(json.dumps(env));p.write_text("modified")
  self.assertNotIn("version",inspect(p))
  self.assertIn("stale_or_tampered_source",[x["status"] for x in inspect_selected(p,pub)["checks"]])
 def test_embedded_and_missing(self):
  p=self.d/"report.html";p.write_text("<html><head></head><body></body></html>")
  self.assertEqual(inspect_selected(p)["status"],"missing")
  side,pub,env=self._signed(p);side.unlink()
  raw=p.read_bytes();p.write_bytes(raw+b"\n<!-- AbyssProvenance:v1:"+base64.b64encode(json.dumps(env).encode())+b" -->\n")
  self.assertIn("verified_key_and_source",[x["status"] for x in inspect_selected(p,pub)["checks"]])
  p.write_bytes(p.read_bytes().replace(b"<body>",b"<body>changed"))
  self.assertIn("stale_or_tampered_source",[x["status"] for x in inspect_selected(p,pub)["checks"]])
 def test_unsafe_sidecar(self):
  p=self.d/"x.html";p.write_text("<html/>");q=self.d/"other.json";q.write_text(json.dumps({"schema":"abyss.signed-passport/1"}))
  p.with_name(p.name+".passport.json").symlink_to(q)
  self.assertEqual(inspect(p),{})
  self.assertIn("unsafe_or_oversized_sidecar",[x["status"] for x in inspect_selected(p)["checks"]])
 def test_unversioned_doc(self):
  p=self.d/"notes.txt";p.write_text("hello");self.assertEqual(Cache().get(p),({},None))
if __name__=="__main__":unittest.main()
