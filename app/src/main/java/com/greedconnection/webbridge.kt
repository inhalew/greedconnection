package com.greedconnection

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import java.io.File

class webbridge(
    private val context: Context,
    private val reader: asarreader,
    private val savedir: File,
    private val steam: steambridge,
    private val onquit: () -> Unit,
    private val onachievement: (String) -> Unit,
    private val onhaptic: () -> Unit
) {
    private fun resolvefile(raw: String): File? {
        val norm = raw.replace('\\', '/')
        if (norm.startsWith("/asar/") || norm == "/asar") return null
        val rel = when {
            norm.startsWith("/game/") -> norm.removePrefix("/game/")
            norm.startsWith("./") -> norm.removePrefix("./")
            norm.startsWith("/") -> norm.trimStart('/')
            else -> norm
        }
        val safe = rel.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }.joinToString("/")
        if (safe.isEmpty()) return savedir
        return File(savedir, safe)
    }

    private fun asarpath(raw: String): String? {
        val norm = raw.replace('\\', '/')
        if (norm.contains("_storage")) return null
        val stripped = when {
            norm.startsWith("/asar/") -> norm.removePrefix("/asar/")
            norm.startsWith("/game/") -> norm.removePrefix("/game/")
            else -> norm
        }
        val candidate = reader.normalize(stripped)
        return if (reader.exists(candidate)) candidate else null
    }

    @JavascriptInterface
    fun existFile(path: String): Boolean {
        val ap = asarpath(path)
        if (ap != null) return true
        val f = resolvefile(path) ?: return false
        return f.exists()
    }

    @JavascriptInterface
    fun makeDir(path: String) {
        val f = resolvefile(path) ?: return
        if (!f.exists()) f.mkdirs()
    }

    @JavascriptInterface
    fun writeFile(path: String, value: String) {
        val f = resolvefile(path) ?: return
        f.parentFile?.mkdirs()
        f.writeText(value, Charsets.UTF_8)
        if (f.name.endsWith(".sav", ignoreCase = true)) {
            steam.synccloudup(savedir, immediate = false)
        }
    }

    @JavascriptInterface
    fun readFile(path: String): String {
        val ap = asarpath(path)
        if (ap != null) return reader.readtext(ap).orEmpty()
        val f = resolvefile(path) ?: return ""
        if (!f.exists() || !f.isFile) return ""
        return runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("")
    }

    @JavascriptInterface
    fun rm(path: String) {
        val f = resolvefile(path) ?: return
        if (f == savedir) return
        f.deleteRecursively()
    }

    @JavascriptInterface
    fun savePhoto(dataurl: String): String {
        return runCatching {
            val b64 = dataurl.substringAfter("base64,", "")
            if (b64.isEmpty()) return ""
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            val filename = "devilconnection-${System.currentTimeMillis()}.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/DevilConnection")
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return ""
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                filename
            } else {
                val dir = File(savedir, "photos").apply { mkdirs() }
                val out = File(dir, filename)
                out.writeBytes(bytes)
                out.absolutePath
            }
        }.getOrDefault("")
    }

    @JavascriptInterface
    fun openUrl(url: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    @JavascriptInterface
    fun getSaveKey(): String = steam.savekey()

    @JavascriptInterface
    fun isOwned(): Boolean = steam.state.value.signedin && steam.state.value.owned == true

    @JavascriptInterface
    fun activateAchievement(name: String) {
        if (name.isBlank()) return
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

    fun injectshim(html: String, settings: usersettings): String {
        val aspect = settings.aspect.key
        val scale = settings.scalepercent / 100f
        val resfactor = settings.resolution.factor
        val memsaver = settings.memorysaver
        val gestures = settings.touchgestures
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
var cfg={aspect:"$aspect",scale:$scale,res:$resfactor,mem:$memsaver,gestures:$gestures};
function torel(p){
var s=String(p||"").replace(/\\/g,"/");
if(s.indexOf("/asar/")===0)s=s.slice(6);
else if(s.indexOf("/game/")===0)s=s.slice(6);
while(s.indexOf("/")===0)s=s.slice(1);
while(s.indexOf("./")===0)s=s.slice(2);
return "/"+s;
}
window.api={
returnProcess:function(){return{platform:"linux",execPath:"/game/DevilConnection"};},
returnDirName:function(){return"/asar";},
returnSingleInstanceLock:function(){return Promise.resolve(true);},
quit:function(){b.quit();return Promise.resolve();},
returnAppPath:function(){return"/game";},
returnRelativePath:function(a,c){return Promise.resolve(c||"");},
existFile:function(p){return b.existFile(String(p));},
makeDir:function(p){b.makeDir(String(p));},
writeFile:function(p,v){b.writeFile(String(p),String(v));},
writeFileEnc:function(p,v){b.writeFile(String(p),String(v));},
readFile:function(p){return b.readFile(String(p));},
readFileDec:function(p){return b.readFile(String(p));},
readFileBin:function(p){return fetch(torel(p)).then(function(r){if(!r.ok)throw new Error("missing "+p);return r.arrayBuffer();}).then(function(ab){return new Uint8Array(ab);});},
rm:function(p){b.rm(String(p));},
unlink:function(p){b.rm(String(p));},
saveFile:function(param){var u=param&&param.dataUrl?param.dataUrl:"";return Promise.resolve(b.savePhoto(u));},
showDialog:function(opt){return Promise.resolve(window.confirm((opt&&opt.message)||"")?0:1);},
setFullScreen:function(){return Promise.resolve();},
applyPatch:function(){return Promise.resolve(false);},
openWebPage:function(u){b.openUrl(String(u));return Promise.resolve();},
readSubDir:function(){return Promise.resolve([]);},
toggleDevTools:function(){return Promise.resolve();},
isMuteAudio:function(){return Promise.resolve();},
captureWindow:function(){return Promise.resolve("");},
registerHotKey:function(){return Promise.resolve();},
getSaveKey:function(){return b.getSaveKey();},
isAppActivated:function(){return Promise.resolve(b.isOwned());},
activateAchievement:function(n){b.activateAchievement(String(n));return Promise.resolve();},
triggerScreenshot:function(){return Promise.resolve();},
log:function(){return Promise.resolve();}
};
function decodeframe(blob){
return new Promise(function(res,rej){
var u=URL.createObjectURL(blob);
var img=new Image();
img.decoding="async";
img.onload=function(){res(img);};
img.onerror=function(e){URL.revokeObjectURL(u);rej(e);};
img.src=u;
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
if(!base)return;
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
}
function hookengine(){
if(window.tyrano&&window.tyrano.base&&!window.tyrano.base.greedhooked){
window.tyrano.base.greedhooked=true;
window.tyrano.base._fitBaseSize=function(w,h){
setTimeout(function(){applylayout(w,h);},60);
};
}
if(cfg.res<0.99&&window.playAPNG&&!window.playAPNG.greedhooked){
var origplay=window.playAPNG;
window.playAPNG=function(apng,canvas,x,y,w,h,rev,onfin,ontick){
if(canvas&&!canvas.greedscaled){
var cw=canvas.width||1280;
var ch=canvas.height||960;
canvas.style.width=cw+"px";
canvas.style.height=ch+"px";
canvas.width=Math.max(1,Math.round(cw*cfg.res));
canvas.height=Math.max(1,Math.round(ch*cfg.res));
canvas.greedscaled=true;
}
return origplay(apng,canvas,x*cfg.res,y*cfg.res,w*cfg.res,h*cfg.res,rev,onfin,ontick);
};
window.playAPNG.greedhooked=true;
}
if(cfg.mem&&window.loadAPNG&&!window.loadAPNG.greedhooked){
window.loadAPNG=function(blob){
return new APNG().load(blob).then(function(pair){
var frames=pair[0];
return Promise.all(frames.map(function(fr){return decodeframe(fr.blob);})).then(function(images){
return{images:images,delays:frames.map(function(fr){return fr.delay*1000;})};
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
return readAsArrayBuffer(item.path).then(function(buf){
return new Promise(function(res){
var w=new Worker("./tyrano/libs/apng.js");
w.onmessage=function(e){
w.terminate();
var frames=e.data.frames;
var delays=e.data.delays;
Promise.all(frames.map(function(fr){return decodeframe(fr.blob);})).then(function(images){
self.apngs[item.name]={images:images,delays:delays};
res();
}).catch(function(){res();});
};
w.onerror=function(){w.terminate();res();};
w.postMessage(buf);
});
}).catch(function(){}).then(next);
}
var slots=[];
for(var i=0;i<Math.min(3,queue.length);i++)slots.push(next());
return Promise.all(slots);
};
}
if(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.ftag&&window.TYRANO.kag.ftag.master_tag&&!window.TYRANO.kag.ftag.master_tag.greedblend){
var mt=window.TYRANO.kag.ftag.master_tag;
mt.greedblend=true;
var lm=mt.layermode;
if(lm&&lm.start){
lm.start=function(pm){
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
el.css("background-image","url("+url+")");
}
el.css("mix-blend-mode",pm.mode);
if(!pm.graphic&&(parseInt(pm.time)||0)<=50)el.attr("data-greedflash","1");
this.kag.layer.getLayer("fix").append(el);
var dur=that.kag.stat.is_skip?0:(parseInt(pm.time)||0);
function show(){
if(el.attr("data-greedfreed")==="1"||!el.parent().length){
el.remove();
if(pm.wait==="true")that.kag.ftag.nextOrder();
return;
}
if(dur<=0){
el.stop(true,false).show();
if(pm.wait==="true")that.kag.ftag.nextOrder();
}else{
el.stop(true,false).fadeIn(dur,function(){
if(el.attr("data-greedfreed")==="1")el.remove();
if(pm.wait==="true")that.kag.ftag.nextOrder();
});
}
}
if(pm.graphic){this.kag.preload(url,show);}else{show();}
if(pm.wait==="false")this.kag.ftag.nextOrder();
};
}
var flm=mt.free_layermode;
if(flm&&flm.start){
flm.start=function(pm){
this.kag.ftag.hideNextImg();
var that=this;
var list=pm.name?${'$'}(".layer_blend_"+pm.name):${'$'}(".blendlayer");
var cnt=list.length;
var n=0;
if(cnt>0){
var dur=that.kag.stat.is_skip?0:(parseInt(pm.time)||0);
list.each(function(){
var obj=${'$'}(this);
obj.attr("data-greedfreed","1");
var done=false;
function kill(){
if(done)return;
done=true;
obj.stop(true,false).remove();
n++;
if(pm.wait==="true"&&cnt===n)that.kag.ftag.nextOrder();
}
if(dur<=0||!obj.is(":visible")){
kill();
}else{
obj.stop(true,false).fadeOut(dur,kill);
setTimeout(kill,dur+120);
}
});
if(pm.wait==="false")this.kag.ftag.nextOrder();
}else{
this.kag.ftag.nextOrder();
}
};
}
var lmm=mt.layermode_movie;
if(lmm&&lmm.start){
var origlmm=lmm.start;
lmm.start=function(pm){
var res=origlmm.call(this,pm);
var v=this.kag.layer.getLayer("fix").find("video.blendvideo").last().get(0);
if(v&&!v.greederr){
v.greederr=true;
v.addEventListener("error",function(){
${'$'}(v).remove();
if(pm.wait==="true")window.TYRANO.kag.ftag.nextOrder();
});
}
return res;
};
}
var kl=window.TYRANO.kag.layer;
if(kl&&kl.getLayerHtml&&!kl.greedlayerhook){
kl.greedlayerhook=true;
var origget=kl.getLayerHtml;
kl.getLayerHtml=function(){
${'$'}(".blendlayer[data-greedfreed='1'],.blendlayer[data-greedflash='1']").stop(true,false).remove();
return origget.apply(this,arguments);
};
if(kl.setLayerHtml){
var origset=kl.setLayerHtml;
kl.setLayerHtml=function(){
var res=origset.apply(this,arguments);
${'$'}(".blendlayer").each(function(){
var el=${'$'}(this);
var bg=el.css("background-image");
var col=el.css("background-color");
if(el.attr("data-greedfreed")==="1"||el.attr("data-greedflash")==="1"||((!bg||bg==="none")&&(col==="rgb(189, 250, 255)"||col==="rgb(255, 250, 112)"||col==="rgb(56, 255, 225)"))){
el.remove();
}
});
return res;
};
}
}
}
}
var hooktimer=setInterval(function(){
hookengine();
var blendok=window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.ftag&&window.TYRANO.kag.ftag.master_tag&&window.TYRANO.kag.ftag.master_tag.greedblend;
var apngok=!cfg.mem||(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.dc&&window.TYRANO.kag.dc.apng&&window.TYRANO.kag.dc.apng.greedhooked);
if(blendok&&apngok){
clearInterval(hooktimer);
}
},150);
setTimeout(function(){clearInterval(hooktimer);},20000);
function unlockaudio(){
try{
if(window.Howler&&window.Howler.ctx&&window.Howler.ctx.state==="suspended")window.Howler.ctx.resume();
if(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.tmp&&window.TYRANO.kag.tmp.audio_context&&window.TYRANO.kag.tmp.audio_context.state==="suspended")window.TYRANO.kag.tmp.audio_context.resume();
}catch(e){}
}
document.addEventListener("pointerdown",unlockaudio,{passive:true});
document.addEventListener("touchstart",unlockaudio,{passive:true});
if(cfg.gestures){
var lptimer=0,skiptimer=0,lpfired=false,skipping=false,twofired=false;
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
clearTimeout(lptimer);clearTimeout(skiptimer);
if(e.touches.length===1){
lpfired=false;
var t=e.touches[0];
sx0=t.clientX;sy0=t.clientY;lptarget=e.target;
lptimer=setTimeout(function(){
lpfired=true;
firermb(lptarget,sx0,sy0);
},420);
}else if(e.touches.length===2){
lpfired=false;twofired=false;
tx0=(e.touches[0].clientX+e.touches[1].clientX)/2;
ty0=(e.touches[0].clientY+e.touches[1].clientY)/2;
skiptimer=setTimeout(function(){
twofired=true;skipping=true;
try{b.haptic();}catch(err){}
try{if(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.key_mouse)window.TYRANO.kag.key_mouse.skip();}catch(err){}
},360);
}
},{passive:true});
document.addEventListener("touchmove",function(e){
if(e.touches.length===1&&lptimer){
var t=e.touches[0];
if(Math.hypot(t.clientX-sx0,t.clientY-sy0)>14){clearTimeout(lptimer);lptimer=0;}
}else if(e.touches.length===2&&!twofired){
var cx=(e.touches[0].clientX+e.touches[1].clientX)/2;
var cy=(e.touches[0].clientY+e.touches[1].clientY)/2;
if(ty0-cy>48&&Math.abs(cx-tx0)<60){
clearTimeout(skiptimer);twofired=true;
try{b.haptic();}catch(err){}
try{if(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.key_mouse)window.TYRANO.kag.key_mouse.backlog();}catch(err){}
}else if(Math.hypot(cx-tx0,cy-ty0)>22){
clearTimeout(skiptimer);
}
}
},{passive:true});
document.addEventListener("touchend",function(e){
clearTimeout(lptimer);lptimer=0;clearTimeout(skiptimer);skiptimer=0;
if(e.touches.length<2)stopskip();
if(lpfired||twofired){
e.preventDefault();
e.stopImmediatePropagation();
if(e.touches.length===0){setTimeout(function(){lpfired=false;twofired=false;},120);}
}
},{capture:true,passive:false});
document.addEventListener("touchcancel",function(){
clearTimeout(lptimer);clearTimeout(skiptimer);stopskip();lpfired=false;twofired=false;
},{passive:true});
document.addEventListener("click",function(e){
if(lpfired||twofired){e.preventDefault();e.stopImmediatePropagation();}
},true);
}
window.addEventListener("resize",function(){
if(window.TYRANO&&window.TYRANO.kag&&window.TYRANO.kag.config){
applylayout(Number(window.TYRANO.kag.config.scWidth)||1280,Number(window.TYRANO.kag.config.scHeight)||960);
}
});
window.addEventListener("orientationchange",function(){setTimeout(function(){window.dispatchEvent(new Event("resize"));},180);});
})();
</script>
""".trimIndent()
        val idx = html.indexOf("<head>", ignoreCase = true)
        if (idx >= 0) {
            return html.substring(0, idx + 6) + "\n" + shim + "\n" + html.substring(idx + 6)
        }
        return shim + "\n" + html
    }
}
