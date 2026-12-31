#!/usr/bin/env python3
"""Compile the actual inert HTML scanner and fallback methods in an isolated JVM fixture."""
import subprocess,pathlib,tempfile,os
root=pathlib.Path(__file__).resolve().parents[1]
model=(root/"телефон/src/main/kotlin/ArtifactPresentation.kt").read_text()
enums=model[model.index("internal enum class ArtifactFace"):model.index("private data class ArtifactVisual")]
source=model[model.index("    private val modelExtensions"):model.index("    fun parseJson")]
source=source.replace('    private fun scalar(j:JSONObject,key:String):String?=(j.opt(key) as? String)?.trim()?.takeIf{it.isNotEmpty()&&it.length<=512}\n',"")
source=source.replace('    fun candidate(e:Entry)=!e.isFolder&&(e.kind==Kind.WEB||e.ext.lowercase(Locale.ROOT) in modelExtensions||e.ext.equals("ipynb",true))\n',"")
scanner=model[model.index("    private val attribute="):model.index("    fun parseTail")]
code='import java.util.Locale\n'+enums+'\ninternal object ArtifactPresentation {\n'+source+scanner+'}\n'+r'''
fun main(){
 val cases=listOf(
   Triple("""<html><head><meta name="abyss:version" content="1.2.3"><meta name="abyss:kind" content="dashboard"></head></html>""","1.2.3",ArtifactFace.Dashboard),
   Triple("""<HEAD><META content='v2.0-beta+1' NAME='abyss:version'><meta content='report' name='abyss:kind'></HEAD>""","v2.0-beta+1",ArtifactFace.Report),
   Triple("""<!-- <head><meta name="abyss:version" content="8.8"> --><head></head>""",null,null),
   Triple("""<head><script>const x='<meta name="abyss:version" content="9.9">';</script></head>""",null,null),
   Triple("""<head><title><meta name="abyss:version" content="9.9"></title></head>""",null,null),
   Triple("""<head><script>const x='<meta name="abyss:version" content="9.9">';""",null,null),
   Triple("""<head></head><body><meta name="abyss:version" content="9.9"></body>""",null,null),
   Triple("""<head><meta name="abyss:version" content="1.2<script>"></head>""",null,null),
   Triple("""<head><meta name="abyss:version" content="123456789012345678901234567890123"></head>""",null,null),
   Triple("""<head><meta name="generator" content="version 9.9"></head>""",null,null),
   Triple("""<head><meta name=abyss:version content=3.0></head>""","3.0",null)
 )
 for((h,v,k) in cases){
   val m=ArtifactPresentation.parseHead(h)
   check(m?.version==v && m?.face==k){"unexpected $m for $h"}
 }
 check(ArtifactPresentation.fallback("glb")==ArtifactFace.Model)
 check(ArtifactPresentation.fallback("html","<script src='three.js'>")==ArtifactFace.Model)
 check(ArtifactPresentation.fallback("html","<script src='chart.js'>")==ArtifactFace.Dashboard)
 check(ArtifactPresentation.fallback("html","<title>version 99</title>")==ArtifactFace.Web)
 check(ArtifactPresentation.label("Artifact 1.html")=="A1")
 println("PASS: 11 inert metadata scanner cases, 5 native fallback cases")
}
'''
lib=pathlib.Path(os.environ["GRADLE_HOME"])/"lib"
with tempfile.TemporaryDirectory() as t:
    p=pathlib.Path(t);(p/"MetadataTest.kt").write_text(code)
    stdlib=lib/"kotlin-stdlib-2.4.21.jar"
    subprocess.run(["java","-cp",str(lib/"*"),"org.jetbrains.kotlin.cli.jvm.K2JVMCompiler","-no-stdlib","-no-reflect","-classpath",str(stdlib),"-d",str(p/"test.jar"),str(p/"MetadataTest.kt")],check=True)
    subprocess.run(["java","-cp",f"{p/'test.jar'}:{stdlib}","MetadataTestKt"],check=True)
