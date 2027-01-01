import unittest,pathlib,tempfile,os
from PIL import Image
from artifact_presentation import PhotoCache,MAX_PHOTO_BYTES
class TestPhotoCache(unittest.TestCase):
    def setUp(self):
        self.t=tempfile.TemporaryDirectory();self.d=pathlib.Path(self.t.name);self.cache=PhotoCache(capacity=2)
    def tearDown(self):self.t.cleanup()
    def test_preview_invalidation(self):
        p=self.d/"picture.png";Image.new("RGBA",(120,60),(255,0,0,255)).save(p)
        px=self.cache.get(p);self.assertEqual(len(px),48*48*4)
        self.assertEqual(px[(24*48+24)*4:(24*48+24)*4+4],bytes([255,0,0,255]))
        self.assertEqual(px,self.cache.get(p))
        Image.new("RGBA",(120,60),(0,255,0,255)).save(p)
        self.assertNotEqual(px,self.cache.get(p))
    def test_format_and_unsafe_inputs(self):
        p=self.d/"fake.png";Image.new("RGB",(10,10)).save(p,format="JPEG");self.assertIsNone(self.cache.get(p))
        p.write_bytes(b"corrupt");self.assertIsNone(self.cache.get(p))
        pic=self.d/"local.png";Image.new("RGB",(10,10)).save(pic)
        link=self.d/"alias.png";link.symlink_to(pic);self.assertIsNone(self.cache.get(link))
        special=self.d/"fifo.png";os.mkfifo(special);self.assertIsNone(self.cache.get(special))
        with p.open("wb") as f:f.truncate(MAX_PHOTO_BYTES+1)
        self.assertIsNone(self.cache.get(p))
        too_wide=self.d/"oversized.png";Image.new("RGB",(9000,1)).save(too_wide);self.assertIsNone(self.cache.get(too_wide))
        svg=p.with_suffix(".svg");svg.write_bytes(b"<svg/>");self.assertIsNone(self.cache.get(svg))
    def test_lru_and_exif(self):
        p=self.d/"rotated.jpg";exif=Image.Exif();exif[274]=6
        Image.new("RGB",(40,20),"red").save(p,exif=exif)
        px=Image.frombytes("RGBA",(48,48),self.cache.get(p))
        bbox=px.getbbox();self.assertLess(bbox[2]-bbox[0],bbox[3]-bbox[1])
        for i in range(3):
            q=self.d/f"{i}.png";Image.new("RGB",(10,10)).save(q);self.cache.get(q)
        self.assertEqual(len(self.cache.entries),2)
if __name__=="__main__":unittest.main()
