package com.greedconnection

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import android.webkit.JavascriptInterface
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.SecureRandom
import java.util.Locale

class webbridge(
    private val context: Context,
    private val reader: asarreader,
    private val savedir: File,
    private val steam: steambridge,
    private val onquit: () -> Unit,
    private val onachievement: (String) -> Unit,
    private val onhaptic: () -> Unit
) {
    @Volatile private var lastopenurl = 0L
    private val canonicalsave = runCatching { savedir.canonicalFile }.getOrDefault(savedir)

    private fun stripprefixes(raw: String): String {
        var norm = raw.replace('\\', '/')
        while (norm.startsWith("/") || norm.startsWith("./")) {
            norm = if (norm.startsWith("/")) norm.substring(1) else norm.substring(2)
        }
        return norm
    }

    private fun resolvefile(raw: String?): File? {
        if (raw.isNullOrEmpty() || raw.indexOf('\u0000') >= 0) return null
        val norm = stripprefixes(raw)
        val lower = norm.lowercase(Locale.ROOT)
        if (lower == "asar" || lower.startsWith("asar/")) return null
        val rel = if (lower.startsWith("game/")) norm.substring(5) else norm
        val segs = rel.split('/')
        if (segs.any { it == ".." }) return null
        val safe = segs.filter { it.isNotEmpty() && it != "." }.joinToString("/")
        if (safe.isEmpty()) return null
        return runCatching {
            val target = File(canonicalsave, safe).canonicalFile
            if (!target.toPath().startsWith(canonicalsave.toPath()) || target == canonicalsave) null else target
        }.getOrNull()
    }

    private fun asarpath(raw: String?): String? {
        if (raw.isNullOrEmpty() || raw.indexOf('\u0000') >= 0) return null
        val norm = stripprefixes(raw)
        val lower = norm.lowercase(Locale.ROOT)
        val stripped = when {
            lower.startsWith("asar/") -> norm.substring(5)
            lower.startsWith("game/") -> norm.substring(5)
            else -> norm
        }
        val candidate = reader.normalize(stripped)
        if (candidate.isEmpty() || candidate.lowercase(Locale.ROOT).contains("_storage")) return null
        return if (reader.existsnormalized(candidate)) candidate else null
    }

    @JavascriptInterface
    fun existFile(path: String?): Boolean {
        val ap = asarpath(path)
        if (ap != null) return true
        val f = resolvefile(path) ?: return false
        return synchronized(gamefiles.savelock) { f.exists() }
    }

    @JavascriptInterface
    fun makeDir(path: String?) {
        val f = resolvefile(path) ?: return
        synchronized(gamefiles.savelock) {
            if (!f.exists()) f.mkdirs()
        }
    }

    private fun utf8withinlimit(s: String, limit: Int): Boolean {
        if (s.length > limit) return false
        if (s.length <= limit / 3) return true
        var bytes = 0
        var i = 0
        val n = s.length
        while (i < n) {
            val c = s[i].code
            bytes += when {
                c < 0x80 -> 1
                c < 0x800 -> 2
                c in 0xD800..0xDBFF && i + 1 < n && s[i + 1].code in 0xDC00..0xDFFF -> {
                    i += 1
                    4
                }
                else -> 3
            }
            if (bytes > limit) return false
            i += 1
        }
        return true
    }

    @JavascriptInterface
    fun writeFile(path: String?, value: String?) {
        if (value == null || !utf8withinlimit(value, maxsavebytes)) return
        val bytes = value.toByteArray(Charsets.UTF_8)
        val f = resolvefile(path) ?: return
        var wrote = false
        synchronized(gamefiles.savelock) {
            if (f.isDirectory) return
            val parent = f.parentFile ?: return
            parent.mkdirs()
            val tmp = File(parent, "${f.name}.tmp")
            runCatching {
                FileOutputStream(tmp).use { fos ->
                    fos.write(bytes)
                }
                if (!tmp.renameTo(f)) {
                    tmp.copyTo(f, overwrite = true)
                    tmp.delete()
                }
                wrote = true
            }.onFailure { t ->
                tmp.delete()
                Log.w("greedweb", "writeFile failed: ${t.javaClass.simpleName}")
            }
        }
        if (wrote && f.name.endsWith(".sav", ignoreCase = true)) {
            steam.synccloudup(savedir, immediate = false)
        }
    }

    @JavascriptInterface
    fun readFile(path: String?): String {
        val ap = asarpath(path)
        if (ap != null) return reader.readtextnormalized(ap).orEmpty()
        val f = resolvefile(path) ?: return ""
        return synchronized(gamefiles.savelock) {
            if (!f.exists() || !f.isFile || f.length() > maxsavebytes.toLong()) ""
            else runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("")
        }
    }

    @JavascriptInterface
    fun rm(path: String?) {
        val f = resolvefile(path) ?: return
        if (f == canonicalsave) return
        var hassav = false
        val deleted = synchronized(gamefiles.savelock) {
            hassav = f.name.endsWith(".sav", ignoreCase = true) ||
                (f.isDirectory && f.walkTopDown().any { it.isFile && it.name.endsWith(".sav", ignoreCase = true) })
            f.deleteRecursively()
        }
        if (deleted && hassav) {
            steam.synccloudup(savedir, immediate = false)
        }
    }

    @JavascriptInterface
    fun savePhoto(dataurl: String?): String {
        if (dataurl.isNullOrEmpty() || dataurl.length > maxphotob64) return ""
        if (!dataurl.startsWith("data:image/png;base64,", ignoreCase = true)) return ""
        return runCatching {
            val rawbytes = dataurl.toByteArray(Charsets.US_ASCII)
            val start = 22
            if (start >= rawbytes.size) return ""
            val bytes = Base64.decode(rawbytes, start, rawbytes.size - start, Base64.DEFAULT)
            if (bytes.size < 8 || !ispng(bytes)) return ""
            val suffix = (SecureRandom().nextInt() and 0xFFFF).toString(16).padStart(4, '0')
            val filename = "devilconnection-${System.currentTimeMillis()}-$suffix.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/DevilConnection")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return ""
                try {
                    val out = resolver.openOutputStream(uri) ?: throw IllegalStateException("stream")
                    out.use { it.write(bytes) }
                    val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                    filename
                } catch (t: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    ""
                }
            } else {
                val dir = File(savedir, "photos").apply { mkdirs() }
                val out = File(dir, filename)
                val tmp = File(dir, "$filename.tmp")
                FileOutputStream(tmp).use { fos ->
                    fos.write(bytes)
                    fos.flush()
                    fos.fd.sync()
                }
                if (!tmp.renameTo(out)) {
                    tmp.copyTo(out, overwrite = true)
                    tmp.delete()
                }
                out.absolutePath
            }
        }.onFailure { t ->
            Log.w("greedweb", "savePhoto failed: ${t.javaClass.simpleName}")
        }.getOrDefault("")
    }

    private fun ispng(bytes: ByteArray): Boolean {
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        for (i in sig.indices) {
            if (bytes[i] != sig[i]) return false
        }
        return true
    }

    @JavascriptInterface
    fun openUrl(url: String?) {
        if (url.isNullOrBlank() || url.length > 2048 || url.any { it.code < 32 }) return
        val now = System.currentTimeMillis()
        if (now - lastopenurl < 1000L) return
        val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return
        if (!parsed.scheme.equals("https", ignoreCase = true) || parsed.host.isNullOrBlank()) return
        lastopenurl = now
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, parsed)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    @JavascriptInterface
    fun getSaveKey(): String = steam.savekey()

    @JavascriptInterface
    fun isOwned(): Boolean = steam.state.value.signedin && steam.state.value.owned == true

    @JavascriptInterface
    fun activateAchievement(name: String?) {
        if (name.isNullOrBlank() || name.length > 128 || !achnameregex.matches(name)) return
        if (!isOwned()) return
        steam.unlockachievement(name)
        onachievement(name)
    }

    @JavascriptInterface
    fun quit() {
        onquit()
    }

    @JavascriptInterface
    fun haptic() {
        onhaptic()
    }

    private fun apngcachebudget(): Long {
        val am = context.getSystemService(ActivityManager::class.java)
        val info = ActivityManager.MemoryInfo()
        val total = if (am != null) {
            am.getMemoryInfo(info)
            info.totalMem
        } else {
            0L
        }
        if (total <= 0L) return 1024L * 1024L * 1024L
        return (total * 18L / 100L).coerceIn(512L * 1024L * 1024L, 2048L * 1024L * 1024L)
    }

    fun injectshim(html: String, settings: usersettings, servertoken: String): String {
        val cfgjson = JSONObject()
            .put("aspect", settings.aspect.key)
            .put("scale", settings.scalepercent / 100.0)
            .put("res", settings.resolution.factor.toDouble())
            .put("mem", settings.memorysaver)
            .put("gestures", settings.touchgestures)
            .put("tok", servertoken)
            .put("budget", apngcachebudget())
            .toString()
            .replace("</", "<\\/")
        val shim = """
<style>
html,body{background:#000!important;width:100vw;height:100vh;margin:0;padding:0;overflow:hidden;overscroll-behavior:none;touch-action:manipulation;-webkit-user-select:none;user-select:none;-webkit-tap-highlight-color:transparent;}
video{background:transparent!important;}
video::-webkit-media-controls,video::-webkit-media-controls-enclosure,video::-webkit-media-controls-panel,video::-webkit-media-controls-overlay-play-button,video::-webkit-media-controls-start-playback-button{display:none!important;opacity:0!important;-webkit-appearance:none!important;}
.remodal{zoom:var(--greedscale,1)!important;max-width:700px!important;}
.alertify{zoom:var(--greedscale,1)!important;}
</style>
<script>
(function(){
var b=window.greednative;
var cfg=$cfgjson;
var audioctxs=[];
function safeasync(p){if(p&&p.catch)p.catch(function(){});}
function cssesc(s){
var str=String(s==null?"":s);
if(window.CSS&&window.CSS.escape)return window.CSS.escape(str);
return str.replace(/([^a-zA-Z0-9_-])/g,"\\${'$'}1");
}
function cssurl(u){
return 'url("'+String(u==null?"":u).replace(/["\\\r\n]/g,"")+'")';
}
function wrapctx(name){
var Orig=window[name];
if(!Orig||Orig.greedwrapped)return;
var Wrapped=function(){
var c=Reflect.construct(Orig,arguments);
audioctxs=audioctxs.filter(function(x){return x&&x.state!=="closed";});
audioctxs.push(c);
return c;
};
Wrapped.prototype=Orig.prototype;
Wrapped.greedwrapped=true;
window[name]=Wrapped;
}
wrapctx("AudioContext");
wrapctx("webkitAudioContext");
window.greedpauseaudio=function(pause){
try{
function togglectx(c){
if(!c||c.state==="closed")return;
if(pause){
if(c.state==="running"){c.greedwasrunning=true;safeasync(c.suspend());}
}else if(c.greedwasrunning){
c.greedwasrunning=false;
safeasync(c.resume());
}
}
for(var i=0;i<audioctxs.length;i++)togglectx(audioctxs[i]);
if(window.Howler&&window.Howler.ctx)togglectx(window.Howler.ctx);
if(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.tmp&&window.TYRANO.kag.tmp.audio_context)togglectx(window.TYRANO.kag.tmp.audio_context);
var els=document.querySelectorAll("audio,video");
for(var j=0;j<els.length;j++){
if(pause){
if(!els[j].paused){els[j].greedwasplaying=true;els[j].pause();}
}else if(els[j].greedwasplaying){
els[j].greedwasplaying=false;
safeasync(els[j].play());
}
}
}catch(e){}
};
function stopmedia(el){
if(!el)return;
if(el.tagName==="VIDEO"||el.tagName==="AUDIO"){
el.greedremoved=true;
try{el.pause();}catch(e){}
try{el.muted=true;}catch(e){}
try{el.removeAttribute("src");}catch(e){}
try{var srcs=el.querySelectorAll("source");for(var i=0;i<srcs.length;i++)srcs[i].removeAttribute("src");}catch(e){}
try{el.load();}catch(e){}
}else if(el.querySelectorAll){
var ms=el.querySelectorAll("video,audio");
for(var j=0;j<ms.length;j++)stopmedia(ms[j]);
}
}
if(window.HTMLMediaElement&&window.HTMLMediaElement.prototype&&window.HTMLMediaElement.prototype.play&&!window.HTMLMediaElement.prototype.play.greedhooked){
var origmplay=window.HTMLMediaElement.prototype.play;
window.HTMLMediaElement.prototype.play=function(){
if(this.greedremoved){
try{this.pause();}catch(e){}
return Promise.resolve();
}
return origmplay.apply(this,arguments);
};
window.HTMLMediaElement.prototype.play.greedhooked=true;
}
if(window.Element&&window.Element.prototype&&window.Element.prototype.remove&&!window.Element.prototype.remove.greedhooked){
var origelrem=window.Element.prototype.remove;
window.Element.prototype.remove=function(){
stopmedia(this);
return origelrem.apply(this,arguments);
};
window.Element.prototype.remove.greedhooked=true;
}
window.greedstopaudio=function(){
try{
if(window.Howler){
if(window.Howler.stop)window.Howler.stop();
if(window.Howler.unload)window.Howler.unload();
if(window.Howler.ctx&&window.Howler.ctx.state!=="closed")safeasync(window.Howler.ctx.close());
}
}catch(e){}
try{
if(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.tmp&&window.TYRANO.kag.tmp.audio_context&&window.TYRANO.kag.tmp.audio_context.state!=="closed"){
safeasync(window.TYRANO.kag.tmp.audio_context.close());
}
}catch(e){}
try{
for(var i=0;i<audioctxs.length;i++){
var c=audioctxs[i];
if(c&&c.state!=="closed")safeasync(c.close());
}
audioctxs=[];
}catch(e){}
try{
var els=document.querySelectorAll("audio,video");
for(var j=0;j<els.length;j++){
els[j].pause();
els[j].muted=true;
els[j].removeAttribute("src");
var srcs=els[j].querySelectorAll("source");
for(var k=0;k<srcs.length;k++)srcs[k].removeAttribute("src");
els[j].load();
}
}catch(e){}
};
function torel(p){
if(p==null)return "/"+cfg.tok+"/";
var s=String(p).replace(/\\/g,"/");
while(s.indexOf("/")===0||s.indexOf("./")===0){
s=s.indexOf("/")===0?s.slice(1):s.slice(2);
}
var low=s.toLowerCase();
if(low.indexOf("asar/")===0)s=s.slice(5);
else if(low.indexOf("game/")===0)s=s.slice(5);
var segs=s.split("/").filter(function(x){return x.length>0;}).map(function(x){return encodeURIComponent(x);});
return "/"+cfg.tok+"/"+segs.join("/");
}
window.api={
returnProcess:function(){return{platform:"linux",execPath:"/game/DevilConnection"};},
returnDirName:function(){return"/asar";},
returnSingleInstanceLock:function(){return Promise.resolve(true);},
quit:function(){b.quit();return Promise.resolve();},
returnAppPath:function(){return"/game";},
returnRelativePath:function(a,c){return Promise.resolve(c||"");},
existFile:function(p){return p==null?false:b.existFile(String(p));},
makeDir:function(p){if(p!=null)b.makeDir(String(p));},
writeFile:function(p,v){if(p!=null)b.writeFile(String(p),v==null?"":String(v));},
writeFileEnc:function(p,v){if(p!=null)b.writeFile(String(p),v==null?"":String(v));},
readFile:function(p){return p==null?"":b.readFile(String(p));},
readFileDec:function(p){return p==null?"":b.readFile(String(p));},
readFileBin:function(p){return fetch(torel(p)).then(function(r){if(!r.ok)throw new Error("missing "+p);return r.arrayBuffer();}).then(function(ab){return new Uint8Array(ab);});},
rm:function(p){if(p!=null)b.rm(String(p));},
unlink:function(p){if(p!=null)b.rm(String(p));},
saveFile:function(param){var u=param&&typeof param.dataUrl==="string"?param.dataUrl:"";return Promise.resolve(b.savePhoto(u));},
showDialog:function(opt){return Promise.resolve(window.confirm((opt&&opt.message)||"")?0:1);},
setFullScreen:function(){return Promise.resolve();},
applyPatch:function(){return Promise.resolve(false);},
openWebPage:function(u){if(typeof u==="string")b.openUrl(u);return Promise.resolve();},
readSubDir:function(){return Promise.resolve([]);},
toggleDevTools:function(){return Promise.resolve();},
isMuteAudio:function(){return Promise.resolve();},
captureWindow:function(){return Promise.resolve("");},
registerHotKey:function(){return Promise.resolve();},
getSaveKey:function(){return b.getSaveKey();},
isAppActivated:function(){return Promise.resolve(b.isOwned());},
activateAchievement:function(n){if(n!=null)b.activateAchievement(String(n));return Promise.resolve();},
triggerScreenshot:function(){return Promise.resolve();},
log:function(){return Promise.resolve();}
};
function closebitmap(img){
if(img&&typeof img.close==="function"){
try{img.close();}catch(e){}
}
}
function closeimages(list){
if(!Array.isArray(list))return;
for(var i=0;i<list.length;i++)closebitmap(list[i]);
}
function readpngsize(blob){
if(!blob||!blob.slice)return Promise.resolve(null);
return blob.slice(0,24).arrayBuffer().then(function(ab){
if(!ab||ab.byteLength<24)return null;
var v=new DataView(ab);
if(v.getUint32(0)!==0x89504e47||v.getUint32(12)!==0x49484452)return null;
var w=v.getUint32(16),h=v.getUint32(20);
return (w>0&&h>0)?{w:w,h:h}:null;
}).catch(function(){return null;});
}
function decodeframe(blob){
if(typeof window.createImageBitmap==="function"){
if(cfg.res<0.99){
return readpngsize(blob).then(function(sz){
if(sz&&sz.w>16&&sz.h>16){
var rw=Math.max(1,Math.round(sz.w*cfg.res));
var rh=Math.max(1,Math.round(sz.h*cfg.res));
return window.createImageBitmap(blob,{resizeWidth:rw,resizeHeight:rh,resizeQuality:"medium"});
}
return window.createImageBitmap(blob);
}).catch(function(){return decodeframeimg(blob);});
}
return window.createImageBitmap(blob).catch(function(){return decodeframeimg(blob);});
}
return decodeframeimg(blob);
}
function decodeframeimg(blob){
return new Promise(function(res,rej){
var u=URL.createObjectURL(blob);
var img=new Image();
img.onload=function(){
if(img.decode){
img.decode().then(function(){URL.revokeObjectURL(u);res(img);},function(){URL.revokeObjectURL(u);res(img);});
}else{
URL.revokeObjectURL(u);
res(img);
}
};
img.onerror=function(e){URL.revokeObjectURL(u);rej(e);};
img.src=u;
});
}
function decodeframes(frames){
var out=new Array(frames.length);
var pos=0;
var failed=false;
function worker(){
if(failed||pos>=frames.length)return Promise.resolve();
var cur=pos++;
return decodeframe(frames[cur].blob).then(function(img){
if(failed){
closebitmap(img);
return;
}
out[cur]=img;
return worker();
},function(err){
failed=true;
throw err;
});
}
var runners=[];
for(var i=0;i<Math.min(2,frames.length);i++)runners.push(worker());
return Promise.all(runners).then(function(){
if(failed){
closeimages(out);
throw new Error("apng decode failed");
}
return out;
},function(err){
failed=true;
closeimages(out);
throw err;
});
}
function applylayout(w,h){
var vw=window.innerWidth||document.documentElement.clientWidth;
var vh=window.innerHeight||document.documentElement.clientHeight;
if(!vw||!vh||!w||!h)return;
var wf=vw/w;
var hf=vh/h;
var sx,sy;
if(cfg.aspect==="stretch"){
sx=wf*cfg.scale;
sy=hf*cfg.scale;
}else if(cfg.aspect==="fill"){
var f=Math.max(wf,hf)*cfg.scale;
sx=f;sy=f;
}else{
var m=Math.min(wf,hf)*cfg.scale;
sx=m;sy=m;
}
var basescale=Math.min(sx,sy);
document.documentElement.style.setProperty("--greedscale",String(basescale));
if(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.tmp){
window.TYRANO.kag.tmp.base_scale=basescale;
}
var base=document.querySelector(".tyrano_base");
if(!base||!document.getElementById("root_layer_game"))return;
var sc=document.getElementById("scale_container");
if(!sc){
if(window.$)$(".tyrano_base").wrapInner('<div id="scale_container">');
sc=document.getElementById("scale_container");
}
if(!sc)return;
var rw=Math.floor(w*sx);
var rh=Math.floor(h*sy);
sc.style.width=w+"px";
sc.style.height=h+"px";
sc.style.transformOrigin="0 0";
sc.style.position="relative";
sc.style.transform=(sx===sy)?("scale("+sx+")"):("scale("+sx+","+sy+")");
base.style.width=rw+"px";
base.style.height=rh+"px";
base.style.marginLeft=Math.floor((vw-rw)/2)+"px";
base.style.marginTop=Math.floor((vh-rh)/2)+"px";
base.style.transform="";
base.style.transformOrigin="";
}
var eyegen=0;
var scenegen=0;
var lasttap=0;
function patchtap(){
if(!window.${'$'}||!window.${'$'}.event||!window.${'$'}.event.tap||window.${'$'}.event.tap.greedfixed)return;
var fn=function(o){
o.each(function(){
var el=window.${'$'}(this);
if(el.data("greedtapbound"))return;
el.data("greedtapbound",true);
el.on("touchstart.greedtap",function(e){
var ts=e.originalEvent&&e.originalEvent.touches;
if(!ts||ts.length!==1){
el.data("event.tap.moved",true);
el.off("touchmove.greedtap touchend.greedtap touchcancel.greedtap");
return;
}
var sx=ts[0].clientX,sy=ts[0].clientY;
el.data("event.tap.moved",false);
el.off("touchmove.greedtap touchend.greedtap touchcancel.greedtap");
el.on("touchmove.greedtap",function(me){
var mt=me.originalEvent&&me.originalEvent.touches;
if(mt&&mt.length===1&&Math.hypot(mt[0].clientX-sx,mt[0].clientY-sy)>18){
el.data("event.tap.moved",true);
}
});
el.one("touchend.greedtap",function(ev){
el.off("touchmove.greedtap touchcancel.greedtap");
if(!el.data("event.tap.moved")){
var now=Date.now();
if(now-lasttap<60)return;
lasttap=now;
ev.preventDefault();
ev.stopPropagation();
el.trigger("tap");
}
});
el.one("touchcancel.greedtap",function(){
el.off("touchmove.greedtap touchend.greedtap");
});
});
});
};
fn.greedfixed=true;
window.${'$'}.event.tap=fn;
}
function clearapngtimers(c){
if(!c)return;
if(c.greedraf){
cancelAnimationFrame(c.greedraf);
c.greedraf=0;
}
if(c.greedtimers){
for(var i=0;i<c.greedtimers.length;i++)clearTimeout(c.greedtimers[i]);
c.greedtimers=[];
}
}
function dropcanvas(c){
if(!c)return;
clearapngtimers(c);
try{c.width=0;c.height=0;}catch(e){}
${'$'}(c).stop(true,false).remove();
}
function purgeapng(names){
var ap=window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.dc&&window.TYRANO.kag.dc.apng;
for(var i=0;i<names.length;i++){
var nm=names[i];
if(!nm)continue;
if(ap&&ap.played)delete ap.played[nm];
${'$'}("#tyrano_base").find("canvas."+cssesc(nm)).each(function(){
this.setAttribute("data-greedfreed","1");
dropcanvas(this);
});
}
}
var apngactiveworkers=0;
var apngwaiters=[];
var apngbudget=cfg.budget||(1024*1024*1024);
function apngbytes(imgs){
if(!Array.isArray(imgs))return 0;
var tot=0;
for(var i=0;i<imgs.length;i++){
var im=imgs[i];
if(!im)continue;
var w=im.width||im.naturalWidth||0;
var h=im.height||im.naturalHeight||0;
tot+=w*h*4;
}
return tot;
}
function evictapngs(ap,keepname){
if(!cfg.mem||!ap||!ap.apngs)return;
var total=0;
var keys=Object.keys(ap.apngs);
for(var i=0;i<keys.length;i++){
var e=ap.apngs[keys[i]];
if(e&&e.images)total+=(e.greedbytes||0);
}
if(total<=apngbudget)return;
var played=ap.played||{};
var list=[];
for(var j=0;j<keys.length;j++){
var k=keys[j];
var item=ap.apngs[k];
if(!item||!item.images||!item.greedpath||k===keepname||played[k])continue;
list.push({k:k,ts:item.greedused||0,b:item.greedbytes||0});
}
list.sort(function(a,b){return a.ts-b.ts;});
for(var m=0;m<list.length&&total>apngbudget;m++){
var ent=ap.apngs[list[m].k];
if(!ent||!ent.images)continue;
closeimages(ent.images);
ent.images=null;
total-=list[m].b;
ent.greedbytes=0;
}
}
function acquireapngslot(){
if(apngactiveworkers<2){
apngactiveworkers++;
return Promise.resolve();
}
return new Promise(function(res){apngwaiters.push(res);});
}
function releaseapngslot(){
if(apngwaiters.length){
var next=apngwaiters.shift();
next();
}else{
apngactiveworkers=Math.max(0,apngactiveworkers-1);
}
}
function decodeapngbuffer(buf){
if(typeof window.Worker!=="function"){
if(typeof window.loadAPNG==="function")return window.loadAPNG(new Blob([buf]));
return Promise.resolve(null);
}
return acquireapngslot().then(function(){
return new Promise(function(res){
var w;
try{
w=new Worker("./tyrano/libs/apng.js");
}catch(err){
releaseapngslot();
res(null);
return;
}
var settled=false;
function finish(val){
if(settled)return;
settled=true;
clearTimeout(to);
w.onmessage=null;
w.onerror=null;
w.onmessageerror=null;
try{w.terminate();}catch(e){}
releaseapngslot();
res(val);
}
var to=setTimeout(function(){finish(null);},20000);
w.onmessage=function(e){
if(settled)return;
try{
var frames=e.data&&Array.isArray(e.data.frames)?e.data.frames:null;
var delays=e.data&&Array.isArray(e.data.delays)?e.data.delays:[];
if(!frames){finish(null);return;}
settled=true;
clearTimeout(to);
w.onmessage=null;
w.onerror=null;
w.onmessageerror=null;
try{w.terminate();}catch(err){}
releaseapngslot();
decodeframes(frames).then(function(images){
res({images:images,delays:delays,greedbytes:apngbytes(images),greedused:Date.now()});
}).catch(function(){res(null);});
}catch(err){finish(null);}
};
w.onerror=function(){finish(null);};
w.onmessageerror=function(){finish(null);};
try{
if(buf&&buf.buffer instanceof ArrayBuffer&&buf.byteOffset===0&&buf.byteLength===buf.buffer.byteLength){
w.postMessage(buf,[buf.buffer]);
}else{
w.postMessage(buf);
}
}catch(err){
finish(null);
}
});
});
}
function ensureapngentry(ap,name,entry){
if(!entry)return Promise.resolve(null);
entry.greedused=Date.now();
if(entry.images&&entry.images.length)return Promise.resolve(entry);
if(!entry.greedpath)return Promise.resolve(null);
if(entry.greedreloading)return entry.greedreloading;
entry.greedreloading=readAsArrayBuffer(entry.greedpath).then(decodeapngbuffer).then(function(parsed){
entry.greedreloading=null;
if(!parsed||!parsed.images||!parsed.images.length)return null;
if(entry.images)closeimages(entry.images);
entry.images=parsed.images;
if(parsed.delays&&parsed.delays.length)entry.delays=parsed.delays;
entry.greedbytes=parsed.greedbytes;
entry.greedused=Date.now();
evictapngs(ap,name);
return entry;
}).catch(function(){
entry.greedreloading=null;
return null;
});
return entry.greedreloading;
}
function hookengine(){
patchtap();
if(window.${'$'}&&window.${'$'}.fn&&window.${'$'}.fn.remove&&!window.${'$'}.fn.remove.greedhooked){
var origjqrem=window.${'$'}.fn.remove;
window.${'$'}.fn.remove=function(sel){
var targets=sel?this.filter(sel):this;
targets.each(function(){stopmedia(this);});
return origjqrem.apply(this,arguments);
};
window.${'$'}.fn.remove.greedhooked=true;
}
if(window.${'$'}&&window.${'$'}.fn&&window.${'$'}.fn.empty&&!window.${'$'}.fn.empty.greedhooked){
var origjqempty=window.${'$'}.fn.empty;
window.${'$'}.fn.empty=function(){
this.each(function(){
if(this.querySelectorAll){
var ms=this.querySelectorAll("video,audio");
for(var i=0;i<ms.length;i++)stopmedia(ms[i]);
}
});
return origjqempty.apply(this,arguments);
};
window.${'$'}.fn.empty.greedhooked=true;
}
if(window.tyrano&&window.tyrano.base&&!window.tyrano.base.greedhooked){
window.tyrano.base.greedhooked=true;
window.tyrano.base._fitBaseSize=function(w,h){
setTimeout(function(){applylayout(w,h);},60);
};
var kc=window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.config;
if(kc&&kc.scWidth&&kc.scHeight&&document.getElementById("scale_container")){
applylayout(Number(kc.scWidth),Number(kc.scHeight));
}
}
if(window.playAPNG&&!window.playAPNG.greedhooked){
window.playAPNG=function(apng,canvas,x,y,w,h,rev,onfin,ontick){
if(!apng||!canvas){
if(onfin)onfin();
return;
}
if(!apng.images||!apng.images.length){
if(apng.greedpath){
var gen0=canvas.greedgen||0;
var apref=window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.dc&&window.TYRANO.kag.dc.apng;
ensureapngentry(apref,apng.greedname||"",apng).then(function(ready){
if(!ready||!ready.images||!ready.images.length||(canvas.greedgen||0)!==gen0||canvas.getAttribute("data-greedfreed")==="1"){
if(onfin)onfin();
return;
}
window.playAPNG(ready,canvas,x,y,w,h,rev,onfin,ontick);
if(typeof canvas.greedonready==="function"){
var cb=canvas.greedonready;
canvas.greedonready=null;
cb(ready);
}
});
return;
}
if(onfin)onfin();
return;
}
apng.greedused=Date.now();
clearapngtimers(canvas);
if(cfg.res<0.99&&!canvas.greedscaled){
var cw=canvas.width||1280;
var ch=canvas.height||960;
canvas.style.width=cw+"px";
canvas.style.height=ch+"px";
canvas.width=Math.max(1,Math.round(cw*cfg.res));
canvas.height=Math.max(1,Math.round(ch*cfg.res));
canvas.greedscaled=true;
}
var s=cfg.res<0.99?cfg.res:1;
var imgs=rev?apng.images.slice().reverse():apng.images;
var rawdls=Array.isArray(apng.delays)?apng.delays:[];
var dls=rev?rawdls.slice().reverse():rawdls;
var ctx=canvas.getContext("2d");
if(!ctx){
if(onfin)onfin();
return;
}
var sched=[];
var acc=0;
for(var k=0;k<imgs.length;k++){
sched.push(acc);
acc+=Math.max(0,Number(dls[k])||0);
}
var allzero=(acc===0&&imgs.length>1);
var startts=0;
var drawn=-1;
var wasconn=canvas.isConnected;
var dx=x*s,dy=y*s,dw=w*s,dh=h*s;
function step(now){
canvas.greedraf=0;
if(canvas.getAttribute("data-greedfreed")==="1")return;
if(canvas.isConnected)wasconn=true;
else if(wasconn)return;
if(!startts)startts=now;
var elapsed=now-startts;
var idx=drawn;
if(allzero){
idx=Math.min(imgs.length-1,drawn+1);
}else{
if(idx<0)idx=0;
while(idx+1<imgs.length&&elapsed>=sched[idx+1]){
if(sched[idx+1]===sched[idx]&&idx===drawn)break;
idx++;
}
}
if(idx>drawn){
var prev=drawn;
drawn=idx;
var im=imgs[idx];
if(im){
try{
ctx.clearRect(0,0,canvas.width,canvas.height);
ctx.drawImage(im,dx,dy,dw,dh);
}catch(e){}
}
if(ontick){
for(var t=prev+1;t<=idx;t++)ontick(t);
}
}
if(drawn>=imgs.length-1){
if(onfin)onfin();
return;
}
canvas.greedraf=requestAnimationFrame(step);
}
canvas.greedraf=requestAnimationFrame(step);
};
window.playAPNG.greedhooked=true;
}
if(cfg.mem&&window.loadAPNG&&!window.loadAPNG.greedhooked){
window.loadAPNG=function(blob){
return new APNG().load(blob).then(function(pair){
var frames=pair[0];
return decodeframes(frames).then(function(images){
return{images:images,delays:frames.map(function(fr){return fr.delay*1000;}),greedbytes:apngbytes(images),greedused:Date.now()};
});
});
};
window.loadAPNG.greedhooked=true;
}
if(cfg.mem&&window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.dc&&window.TYRANO.kag.dc.apng&&!window.TYRANO.kag.dc.apng.greedhooked){
var ap=window.TYRANO.kag.dc.apng;
ap.greedhooked=true;
ap.load=function(){
var self=this;
var queue=self.loads.slice();
self.loads=[];
if(!queue.length)return Promise.resolve();
var idx=0;
function next(){
if(idx>=queue.length)return Promise.resolve();
var item=queue[idx++];
return readAsArrayBuffer(item.path).then(decodeapngbuffer).then(function(parsed){
if(parsed){
parsed.greedpath=item.path;
parsed.greedname=item.name;
var old=self.apngs[item.name];
if(old&&old.images)closeimages(old.images);
self.apngs[item.name]=parsed;
evictapngs(self,item.name);
}
}).catch(function(){}).then(next);
}
var slots=[];
for(var i=0;i<Math.min(2,queue.length);i++)slots.push(next());
return Promise.all(slots);
};
}
var mt=window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.ftag&&window.TYRANO.kag.ftag.master_tag;
if(mt){
if(mt.layermode&&mt.layermode.start&&!mt.layermode.greedhooked){
mt.layermode.greedhooked=true;
mt.layermode.start=function(pm){
this.kag.ftag.hideNextImg();
var that=this;
var el=${'$'}("<div class='layer_blend_mode blendlayer' style='display:none;position:absolute;width:100%;height:100%'></div>").css("z-index",pm.zindex);
if(pm.name)el.addClass("layer_blend_"+pm.name);
if(pm.color&&!pm.graphic)el.css("background-color",${'$'}.convertColor(pm.color));
if(pm.opacity)el.css("opacity",${'$'}.convertOpacity(pm.opacity));
var folder=pm.folder||"image";
var url="";
if(pm.graphic){
url="./data/"+folder+"/"+pm.graphic;
el.css("background-image",cssurl(url));
}
el.css("mix-blend-mode",pm.mode);
if(!pm.graphic&&(parseInt(pm.time)||0)<=50)el.attr("data-greedflash","1");
this.kag.layer.getLayer("fix").append(el);
var dur=that.kag.stat.is_skip?0:(parseInt(pm.time)||0);
var myscene=scenegen;
function show(){
if(el.attr("data-greedfreed")==="1"||!el.parent().length){
el.remove();
return;
}
if(dur<=0){
el.stop(true,false).show();
if(pm.wait==="true"&&scenegen===myscene)that.kag.ftag.nextOrder();
}else{
el.stop(true,false).fadeIn(dur,function(){
if(el.attr("data-greedfreed")==="1")el.remove();
if(pm.wait==="true"&&scenegen===myscene)that.kag.ftag.nextOrder();
});
}
}
if(pm.graphic){this.kag.preload(url,show);}else{show();}
if(pm.wait==="false")this.kag.ftag.nextOrder();
};
}
if(mt.free_layermode&&mt.free_layermode.start&&!mt.free_layermode.greedhooked){
mt.free_layermode.greedhooked=true;
mt.free_layermode.start=function(pm){
this.kag.ftag.hideNextImg();
var that=this;
var nm=pm.name?String(pm.name):"";
var list=nm?${'$'}(".layer_blend_"+cssesc(nm)):${'$'}(".blendlayer");
var cnt=list.length;
var n=0;
var myscene=scenegen;
if(cnt>0){
var dur=that.kag.stat.is_skip?0:(parseInt(pm.time)||0);
list.each(function(){
var obj=${'$'}(this);
obj.attr("data-greedfreed","1");
var done=false;
var killtid=0;
function kill(){
if(done)return;
done=true;
if(killtid){clearTimeout(killtid);killtid=0;}
obj.stop(true,false).remove();
n++;
if(pm.wait==="true"&&cnt===n&&scenegen===myscene)that.kag.ftag.nextOrder();
}
if(dur<=0||!obj.is(":visible")){
kill();
}else{
obj.stop(true,false).fadeOut(dur,kill);
killtid=setTimeout(kill,dur+120);
}
});
if(pm.wait==="false")this.kag.ftag.nextOrder();
}else{
this.kag.ftag.nextOrder();
}
};
}
if(mt.layermode_movie&&mt.layermode_movie.start&&!mt.layermode_movie.greedhooked){
mt.layermode_movie.greedhooked=true;
var origlmm=mt.layermode_movie.start;
mt.layermode_movie.start=function(pm){
var res=origlmm.call(this,pm);
var v=this.kag.layer.getLayer("fix").find("video.blendvideo").last().get(0);
if(v&&!v.greederr){
v.greederr=true;
var myscene=scenegen;
v.addEventListener("error",function(){
${'$'}(v).remove();
if(pm.wait==="true"&&!v.greedremoved&&scenegen===myscene)window.TYRANO.kag.ftag.nextOrder();
},{once:true});
}
return res;
};
}
if(mt.play_apng&&mt.play_apng.start&&!mt.play_apng.greedhooked){
mt.play_apng.greedhooked=true;
mt.play_apng.start=function(pm){
var that=this;
var nm=pm.name?String(pm.name):"";
if(!nm){
this.kag.ftag.nextOrder();
return;
}
if(nm==="meake"||nm==="metozi")eyegen++;
else if(nm==="meake_")purgeapng(["meake","metozi"]);
else if(nm==="makuake"||nm==="makuake_geki"||nm==="makuake_end")purgeapng(["meake","metozi","metozi_","meake_","debi_fuki_show","kupya_fuki_show","kupya_fuki2_show","kupya_fuki3_show"]);
var layer=pm.mode?"fix":pm.layer;
var targetlayer=this.kag.layer.getLayer(layer,pm.page);
var autofree=(pm.free===true||pm.free==="true");
var fukipop=(nm==="debi_fuki_show"||nm==="kupya_fuki_show"||nm==="kupya_fuki2_show"||nm==="kupya_fuki3_show");
var escname=cssesc(nm);
var data=this.kag.dc.apng.apngs[nm];
if(!data){
this.kag.ftag.nextOrder();
return;
}
${'$'}("#tyrano_base").find("canvas."+escname+"[data-greedfreed='1']").each(function(){
dropcanvas(this);
});
var existing=targetlayer.find("canvas."+escname);
if(!this.kag.dc.apng.played[nm]||this.kag.dc.apng.played[nm].layer!==layer||existing.length===0){
${'$'}("#tyrano_base").find("canvas."+escname).each(function(){
dropcanvas(this);
});
var newc=document.createElement("canvas");
newc.className=nm;
newc.width=Number(this.kag.config.scWidth)||1280;
newc.height=Number(this.kag.config.scHeight)||960;
targetlayer.append(newc);
}
var canvas=targetlayer.find("canvas."+escname).last();
canvas.removeAttr("data-greedfreed").stop(true,false).show();
canvas.css("position","absolute").css("z-index",pm.mode?1000000:pm.zindex);
if(pm.mode)canvas.css("mix-blend-mode",pm.mode);
var raw=canvas[0];
var gen=(raw.greedgen||0)+1;
raw.greedgen=gen;
this.kag.dc.apng.played[nm]={layer:layer,page:pm.mode?null:pm.page};
function finishfree(){
if(!autofree||raw.greedgen!==gen)return;
if(that.kag.dc.apng.played[nm])delete that.kag.dc.apng.played[nm];
dropcanvas(raw);
if(nm==="meake_")purgeapng(["meake","metozi","metozi_","meake_"]);
}
function scheduletimers(ap){
if(raw.greedgen!==gen||raw.getAttribute("data-greedfreed")==="1")return;
var tot=0;
if(ap&&ap.delays){
for(var i=0;i<ap.delays.length;i++)tot+=ap.delays[i]||0;
}
if(!raw.greedtimers)raw.greedtimers=[];
if(autofree){
raw.greedtimers.push(setTimeout(finishfree,tot+400));
}else if(fukipop){
raw.greedtimers.push(setTimeout(function(){
if(raw.greedgen!==gen)return;
if(that.kag.dc.apng.played[nm])delete that.kag.dc.apng.played[nm];
dropcanvas(raw);
},tot+600));
}
}
if(!data.images||!data.images.length){
raw.greedonready=scheduletimers;
}else{
raw.greedonready=null;
}
playAPNG(data,raw,Number(pm.x)||0,Number(pm.y)||0,Number(pm.width)||300,Number(pm.height)||300,false,finishfree,function(index){
that.kag.dc.apng.frames[nm]=index;
});
if(data.images&&data.images.length){
scheduletimers(data);
}
this.kag.ftag.nextOrder();
};
}
if(mt.chara_hide_all&&mt.chara_hide_all.start&&!mt.chara_hide_all.greedhooked){
mt.chara_hide_all.greedhooked=true;
var origcha=mt.chara_hide_all.start;
mt.chara_hide_all.start=function(pm){
purgeapng(["debi_fuki_show","kupya_fuki_show","kupya_fuki2_show","kupya_fuki3_show"]);
return origcha.apply(this,arguments);
};
}
if(mt.position&&mt.position.start&&!mt.position.greedhooked){
mt.position.greedhooked=true;
var origpos=mt.position.start;
mt.position.start=function(pm){
if(pm&&(pm.frame==="Message.png"||pm.frame==="Message4.png")){
purgeapng(["meake","metozi"]);
var curgen=eyegen;
setTimeout(function(){
if(eyegen===curgen)purgeapng(["meake","metozi","metozi_","meake_"]);
},900);
}
return origpos.apply(this,arguments);
};
}
if(mt.free_apng&&mt.free_apng.start&&!mt.free_apng.greedhooked){
mt.free_apng.greedhooked=true;
mt.free_apng.start=function(pm){
var that=this;
var stopflag=(pm.stop===true||pm.stop==="true");
var waitflag=(pm.wait===true||pm.wait==="true");
var nm=pm.name?String(pm.name):"";
if(!nm){
if(!stopflag)this.kag.ftag.nextOrder();
return;
}
var dur=that.kag.stat.is_skip?0:(parseInt(pm.time)||0);
var list=${'$'}("#tyrano_base").find("canvas."+cssesc(nm));
delete this.kag.dc.apng.played[nm];
if(!list.length){
if(!stopflag)this.kag.ftag.nextOrder();
return;
}
var cnt=list.length;
var n=0;
var myscene=scenegen;
list.each(function(){
var raw=this;
var obj=${'$'}(this);
obj.attr("data-greedfreed","1");
clearapngtimers(raw);
var done=false;
var killtid=0;
function kill(){
if(done)return;
done=true;
if(killtid){clearTimeout(killtid);killtid=0;}
dropcanvas(raw);
n++;
if(waitflag&&cnt===n&&!stopflag&&scenegen===myscene)that.kag.ftag.nextOrder();
}
if(dur<=0||!obj.is(":visible")){
kill();
}else{
obj.stop(true,false).fadeOut(dur,kill);
killtid=setTimeout(kill,dur+120);
}
});
if(!waitflag&&!stopflag)this.kag.ftag.nextOrder();
};
}
}
var kl=window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.layer;
if(kl){
var getfn=kl.getLayeyHtml?"getLayeyHtml":(kl.getLayerHtml?"getLayerHtml":"");
if(getfn&&!kl.greedgethook){
kl.greedgethook=true;
var origget=kl[getfn];
kl[getfn]=function(){
${'$'}(".blendlayer[data-greedfreed='1'],.blendlayer[data-greedflash='1']").stop(true,false).remove();
${'$'}("#tyrano_base").find("canvas[data-greedfreed='1'],canvas.debi_fuki_show,canvas.kupya_fuki_show,canvas.kupya_fuki2_show,canvas.kupya_fuki3_show").each(function(){dropcanvas(this);});
return origget.apply(this,arguments);
};
}
if(kl.setLayerHtml&&!kl.setLayerHtml.greedhooked){
var origset=kl.setLayerHtml;
kl.setLayerHtml=function(){
scenegen++;
var res=origset.apply(this,arguments);
${'$'}(".blendlayer").each(function(){
var el=${'$'}(this);
var bg=el.css("background-image");
var col=el.css("background-color");
if(el.attr("data-greedfreed")==="1"||el.attr("data-greedflash")==="1"||((!bg||bg==="none")&&(col==="rgb(189, 250, 255)"||col==="rgb(255, 250, 112)"||col==="rgb(56, 255, 225)"))){
el.remove();
}
});
var backcfg=Boolean(this.kag&&this.kag.stat&&this.kag.stat.f&&this.kag.stat.f.backFromConfig);
var msgel=this.getLayer("message0","fore");
var msgbg=msgel?String(msgel.find(".message_outer").css("background-image")||""):"";
var inzyagan=msgbg.indexOf("Message_zyagan.png")!==-1;
if(!backcfg){
${'$'}("#tyrano_base").find("canvas").each(function(){
dropcanvas(this);
});
if(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.dc&&window.TYRANO.kag.dc.apng){
window.TYRANO.kag.dc.apng.played={};
}
}else if(!inzyagan){
purgeapng(["meake","metozi","metozi_","meake_","debi_fuki_show","kupya_fuki_show","kupya_fuki2_show","kupya_fuki3_show"]);
}
return res;
};
kl.setLayerHtml.greedhooked=true;
}
}
}
var hookticks=0;
var hooktid=0;
function schedulehook(){
hooktid=0;
hookticks++;
hookengine();
var mt=window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.ftag&&window.TYRANO.kag.ftag.master_tag;
var kl=window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.layer;
var baseok=window.tyrano&&window.tyrano.base&&window.tyrano.base.greedhooked;
var playok=window.playAPNG&&window.playAPNG.greedhooked;
var loadok=!cfg.mem||!window.loadAPNG||window.loadAPNG.greedhooked;
var blendok=mt&&mt.layermode&&mt.layermode.greedhooked&&mt.free_layermode&&mt.free_layermode.greedhooked&&(!mt.layermode_movie||mt.layermode_movie.greedhooked);
var apngtagok=mt&&mt.play_apng&&mt.play_apng.greedhooked&&mt.free_apng&&mt.free_apng.greedhooked&&mt.position&&mt.position.greedhooked&&(!mt.chara_hide_all||mt.chara_hide_all.greedhooked);
var apngok=!cfg.mem||(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.dc&&window.TYRANO.kag.dc.apng&&window.TYRANO.kag.dc.apng.greedhooked);
var layerok=kl&&kl.setLayerHtml&&kl.setLayerHtml.greedhooked&&kl.greedgethook;
var tapok=window.${'$'}&&window.${'$'}.event&&window.${'$'}.event.tap&&window.${'$'}.event.tap.greedfixed&&window.${'$'}.fn&&window.${'$'}.fn.remove&&window.${'$'}.fn.remove.greedhooked;
if(!(baseok&&playok&&loadok&&blendok&&apngtagok&&apngok&&layerok&&tapok)&&hookticks<280){
hooktid=setTimeout(schedulehook,hookticks<50?100:500);
}
}
document.addEventListener("DOMContentLoaded",function(){
patchtap();
if(hooktid){clearTimeout(hooktid);hooktid=0;}
schedulehook();
},true);
hooktid=setTimeout(schedulehook,0);
function unlockaudio(){
try{
if(window.Howler&&window.Howler.ctx&&window.Howler.ctx.state==="suspended")window.Howler.ctx.resume();
if(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.tmp&&window.TYRANO.kag.tmp.audio_context&&window.TYRANO.kag.tmp.audio_context.state==="suspended")window.TYRANO.kag.tmp.audio_context.resume();
}catch(e){}
}
document.addEventListener("pointerdown",unlockaudio,{passive:true});
document.addEventListener("touchstart",unlockaudio,{passive:true});
if(cfg.gestures){
var lptimer=0,skiptimer=0,resettimer=0,lpfired=false,skipping=false,twofired=false;
var sx0=0,sy0=0,tx0=0,ty0=0,lptarget=null;
function firermb(el,x,y){
var t=el||document.body;
try{b.haptic();}catch(e){}
t.dispatchEvent(new MouseEvent("mousedown",{bubbles:true,cancelable:true,button:2,buttons:2,which:3,clientX:x,clientY:y}));
t.dispatchEvent(new MouseEvent("mouseup",{bubbles:true,cancelable:true,button:2,buttons:0,which:3,clientX:x,clientY:y}));
t.dispatchEvent(new MouseEvent("contextmenu",{bubbles:true,cancelable:true,button:2,buttons:0,which:3,clientX:x,clientY:y}));
}
function stopskip(){
if(!skipping)return;
skipping=false;
try{if(window.TYRANO&&window.TYRANO.kag)window.TYRANO.kag.stat.is_skip=false;}catch(e){}
}
document.addEventListener("touchstart",function(e){
clearTimeout(lptimer);clearTimeout(skiptimer);clearTimeout(resettimer);
if(e.touches.length===1){
lpfired=false;twofired=false;
var t=e.touches[0];
sx0=t.clientX;sy0=t.clientY;lptarget=e.target;
lptimer=setTimeout(function(){
lptimer=0;
lpfired=true;
var tgt=lptarget;
lptarget=null;
firermb(tgt,sx0,sy0);
},650);
}else if(e.touches.length===2){
lpfired=false;twofired=false;lptarget=null;
tx0=(e.touches[0].clientX+e.touches[1].clientX)/2;
ty0=(e.touches[0].clientY+e.touches[1].clientY)/2;
skiptimer=setTimeout(function(){
skiptimer=0;
twofired=true;
try{b.haptic();}catch(err){}
try{
if(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.key_mouse){
var wasskip=Boolean(window.TYRANO.kag.stat&&window.TYRANO.kag.stat.is_skip);
if(!wasskip){
skipping=true;
window.TYRANO.kag.key_mouse.skip();
}
}
}catch(err){}
},360);
}
},{passive:true});
document.addEventListener("touchmove",function(e){
if(e.touches.length===1&&lptimer){
var t=e.touches[0];
if(Math.hypot(t.clientX-sx0,t.clientY-sy0)>14){clearTimeout(lptimer);lptimer=0;lptarget=null;}
}else if(e.touches.length===2&&!twofired){
var cx=(e.touches[0].clientX+e.touches[1].clientX)/2;
var cy=(e.touches[0].clientY+e.touches[1].clientY)/2;
if(ty0-cy>48&&Math.abs(cx-tx0)<60){
clearTimeout(skiptimer);skiptimer=0;twofired=true;
try{b.haptic();}catch(err){}
try{if(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.key_mouse)window.TYRANO.kag.key_mouse.backlog();}catch(err){}
}else if(Math.hypot(cx-tx0,cy-ty0)>22){
clearTimeout(skiptimer);skiptimer=0;
}
}
},{passive:true});
document.addEventListener("touchend",function(e){
clearTimeout(lptimer);lptimer=0;lptarget=null;clearTimeout(skiptimer);skiptimer=0;
if(e.touches.length<2)stopskip();
if(lpfired||twofired){
e.preventDefault();
e.stopImmediatePropagation();
if(e.touches.length===0){resettimer=setTimeout(function(){lpfired=false;twofired=false;},120);}
return;
}
if(e.touches.length===0&&window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.stat&&window.TYRANO.kag.stat.is_hide_message){
window.TYRANO.kag.layer.showMessageLayers();
e.preventDefault();
e.stopImmediatePropagation();
}
},{capture:true,passive:false});
document.addEventListener("touchcancel",function(){
clearTimeout(lptimer);lptimer=0;lptarget=null;clearTimeout(skiptimer);skiptimer=0;clearTimeout(resettimer);stopskip();lpfired=false;twofired=false;
},{passive:true});
document.addEventListener("click",function(e){
if(lpfired||twofired){e.preventDefault();e.stopImmediatePropagation();}
},true);
}
var resizeraf=0;
var orienttid=0;
window.addEventListener("resize",function(){
if(resizeraf)return;
resizeraf=requestAnimationFrame(function(){
resizeraf=0;
if(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.config){
applylayout(Number(window.TYRANO.kag.config.scWidth)||1280,Number(window.TYRANO.kag.config.scHeight)||960);
}
});
});
window.addEventListener("orientationchange",function(){
if(orienttid)clearTimeout(orienttid);
orienttid=setTimeout(function(){orienttid=0;window.dispatchEvent(new Event("resize"));},180);
});
})();
</script>
""".trimIndent()
        val headmatch = headregex.find(html)
        if (headmatch != null) {
            val pos = headmatch.range.last + 1
            return html.substring(0, pos) + "\n" + shim + "\n" + html.substring(pos)
        }
        return shim + "\n" + html
    }

    companion object {
        private const val maxsavebytes = 32 * 1024 * 1024
        private const val maxphotob64 = 24 * 1024 * 1024
        private val achnameregex = Regex("^[A-Za-z0-9_.-]+$")
        private val headregex = Regex("<head(\\s[^>]*)?>", RegexOption.IGNORE_CASE)
    }
}
