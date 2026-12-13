package com.personal.gametranslator

import android.Manifest
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.text.InputType
import android.view.*
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import kotlinx.coroutines.*
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences("translator_prefs",0) }
    private val vault by lazy { Vault(this) }
    private val scope = MainScope()
    private val tabs = listOf("Home","Translate","API Keys","Appearance","Tools")
    private lateinit var page:LinearLayout
    private lateinit var nav:LinearLayout
    private lateinit var scroll:ScrollView
    private var tab=0
    private var refreshPreview:()->Unit={}
    private val cyan="#61F3DB"
    private val muted="#B5CAE8"
    private val capture=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){ r ->
        if(r.resultCode==RESULT_OK && r.data!=null && Settings.canDrawOverlays(this)){
            startForegroundService(Intent(this,TranslatorService::class.java)
                .putExtra("RESULT_CODE",r.resultCode).putExtra("DATA",r.data))
            moveTaskToBack(true)
        } else note("Capture cancelled")
    }
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun paint(s:String)=Color.parseColor(s)
    private fun glass(a:String="#342E72BE",b:String="#22295B93",radius:Int=20)=
        GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(paint(a),paint(b))).apply {
            cornerRadius=dp(radius).toFloat()
            setStroke(dp(1),paint("#386ABFED"))
        }
    private fun column()=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
    private fun LinearLayout.attach(v:View,gap:Int=6){
        addView(v, if(orientation==LinearLayout.HORIZONTAL)
            LinearLayout.LayoutParams(0,-2,1f).apply { setMargins(dp(1),0,dp(1),0) }
        else LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(gap) })
    }
    private fun LinearLayout.label(s:String,size:Int=14,col:String=muted)=TextView(this@MainActivity).also {
        it.text=s; it.textSize=size.toFloat(); it.setTextColor(paint(col))
        it.setLineSpacing(dp(2).toFloat(),1f)
        if(size>=16) it.typeface=Typeface.create("sans-serif-medium",0)
        attach(it)
    }
    private fun LinearLayout.action(s:String,active:Boolean=false,click:()->Unit)=
        label(s,if(orientation==0) 12 else 15,if(active) "#FFFFFF" else "#C8EBFF").apply {
            gravity=Gravity.CENTER; minHeight=dp(48)
            background=if(active) glass("#2576FF","#1251DF",14) else glass("#352D69B0","#241D5298",14)
            setOnClickListener { click() }
        }
    private fun LinearLayout.row(block:LinearLayout.()->Unit){
        val r=LinearLayout(this@MainActivity)
        attach(r,10); r.block()
    }
    private fun card(title:String,block:LinearLayout.()->Unit){
        val c=column()
        page.attach(c,14)
        c.background=glass()
        c.setPadding(dp(16),dp(10),dp(16),dp(16))
        c.label(title,17,"#F3FAFF")
        c.block()
    }
    private fun str(k:String,d:String="")=prefs.getString(k,d).orEmpty()
    private fun bool(k:String,d:Boolean=false)=prefs.getBoolean(k,d)
    private fun put(k:String,v:String){ prefs.edit().putString(k,v).apply(); refreshPreview() }
    private fun LinearLayout.field(title:String,key:String,default:String=""){
        label(title,13,cyan)
        val e=EditText(this@MainActivity)
        e.setText(str(key,default)); e.setTextColor(Color.WHITE); e.textSize=16f
        e.background=glass("#61000923","#500A1835",12); e.setPadding(dp(10),dp(10),dp(10),dp(10))
        e.minHeight=dp(48); e.doAfterTextChanged { put(key,it.toString()) }; attach(e)
    }
    private fun LinearLayout.toggle(title:String,key:String,d:Boolean=false){
        val box=androidx.appcompat.widget.SwitchCompat(this@MainActivity)
        box.text=title; box.isChecked=bool(key,d); box.minHeight=dp(48); box.setTextColor(Color.WHITE)
        box.setOnCheckedChangeListener { _,v->prefs.edit().putBoolean(key,v).apply();refreshPreview() }
        attach(box)
    }
    private fun LinearLayout.slider(title:String,key:String,lo:Int,hi:Int,d:Int,unit:String){
        val n=prefs.getInt(key,d).coerceIn(lo,hi)
        val l=label("$title   $n$unit",14,cyan)
        val bar=SeekBar(this@MainActivity)
        bar.max=hi-lo;bar.progress=n-lo
        bar.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onProgressChanged(b:SeekBar,value:Int,user:Boolean){
                l.text="$title   ${lo+value}$unit"
                prefs.edit().putInt(key,lo+value).apply();refreshPreview()
            }
            override fun onStartTrackingTouch(b:SeekBar){}
            override fun onStopTrackingTouch(b:SeekBar){}
        })
        attach(bar)
    }
    private fun note(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        // Migrate the old default Gemini 2.5 model IDs; preserve custom model selections.
        val modelEdit=prefs.edit()
        var modelDefaultsChanged=false
        if(prefs.getString("preferred",null)==null || prefs.getString("preferred",null)=="gemini-2.5-flash"){
            modelEdit.putString("preferred",GeminiTranslator.primary);modelDefaultsChanged=true
        }
        if(prefs.getString("fallback",null)==null || prefs.getString("fallback",null)=="gemini-2.5-flash-lite"){
            modelEdit.putString("fallback",GeminiTranslator.secondary);modelDefaultsChanged=true
        }
        if(modelDefaultsChanged)modelEdit.apply()
        // Allow normal Android screenshots of the app. API-key entry dialog remains FLAG_SECURE.
        window.statusBarColor=paint("#0B1F42");window.navigationBarColor=paint("#07152D")
        val root=column()
        root.background=glass("#102D5A","#040C1D",0)
        page=column();scroll=ScrollView(this);scroll.addView(page)
        val pad=dp(16)+((resources.displayMetrics.widthPixels-dp(600))/2).coerceAtLeast(0)
        page.setPadding(pad,dp(20),pad,dp(30))
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        nav=LinearLayout(this);nav.setPadding(dp(3),dp(8),dp(3),dp(8));nav.setBackgroundColor(paint("#07152D"))
        root.attach(nav,0);setContentView(root)
        tab=savedInstanceState?.getInt("tab")?:0
        render()
    }
    override fun onSaveInstanceState(outState:Bundle){outState.putInt("tab",tab);super.onSaveInstanceState(outState)}
    override fun onResume(){super.onResume();if(tab==0||tab==4||tab==2)render()}
    override fun onDestroy(){scope.cancel();super.onDestroy()}
    private fun render(target:Int=tab){
        val changed=target!=tab
        val y=if(changed)0 else scroll.scrollY
        tab=target;page.removeAllViews();nav.removeAllViews();refreshPreview={}
        tabs.forEachIndexed { i,t->
            nav.action(t,i==tab){render(i)}.apply {
                textSize=11f
                setCompoundDrawablesWithIntrinsicBounds(intArrayOf(R.drawable.home,R.drawable.translate,R.drawable.keys,R.drawable.appearance,R.drawable.tools)[i],0,0,0)
                val icon=compoundDrawables[0]
                icon.setTint(paint(if(i==tab)"#FFFFFF" else muted))
                setCompoundDrawablesWithIntrinsicBounds(null,icon,null,null)
                minHeight=dp(58)
            }
        }
        page.label("GAME SCREEN TRANSLATOR    /    4.2.2 PRO",12,cyan).letterSpacing=0.09f
        page.label(if(tab==0)"Dashboard" else tabs[tab],29,"#FFFFFF")
        if(tab==0||tab==3) preview()
        when(tab){
            0->home()
            1->{
                card("Natural translation"){
                    field("Source language · Latin OCR","source","Auto")
                    field("Target language","target_lang","Burmese")
                    label("Preserve full sentences, emotion and paragraph order.")
                }
                tones()
                card("Story context"){
                    field("Protected names · comma separated","protected_names","KO Kyaw, Sky, Annie, Your Thoughts")
                    field("Custom glossary · term = translation","glossary_rules")
                    field("Character gender & relationships","characters")
                    toggle("Remember recent dialogue","memory",true)
                }
            }
            2->keys()
            3->appearance()
            else->tools()
        }
        page.label("Settings save automatically. Restart capture after changing scan or overlay options.",12)
        scroll.post { scroll.scrollTo(0,y) }
        if(changed){page.alpha=0.65f;page.animate().alpha(1f).setDuration(150).start()}
    }
    private fun preview()=card("Live subtitle preview"){
        val box=column();attach(box,12)
        box.setPadding(dp(14),dp(10),dp(14),dp(16))
        val text=box.label("")
        refreshPreview={
            GlassStyleHelper.applyPreviewStyle(this@MainActivity,box,null,text,str("glass_theme","dark"),
                prefs.getInt("glass_opacity",75),str("text_color","#FFFFFF"),str("speaker_color","#4FC3F7"),
                prefs.getInt("font_size",16).toFloat(),bool("text_shadow",true))
        }
        refreshPreview()
    }
    private fun tones()=card("Translation tone"){
        row { listOf("vn" to "Story / VN","rpg" to "RPG / Epic","casual" to "Casual").forEach { (k,t)->
            action(t,str("tone_mode","vn")==k){put("tone_mode",k);render()}
        } }
    }
    private fun permission()=Settings.canDrawOverlays(this)
    private fun overlaySettings(){startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))}
    private fun home(){
        card("Session"){
            row { listOf("Game","Novel / Web").forEachIndexed { i,t->
                action(t,bool("novel_mode")== (i==1)){
                    prefs.edit().putBoolean("novel_mode",i==1).putBoolean("scrollable_box",i==1).apply();render()
                }
            } }
            label("Gemini API Keys  ·  "+(0..2).filter{vault.hasKey(it)}.joinToString("   "){"${'A'+it}  ${vault.status(it)}"}.ifEmpty{"No keys"})
            label(if(TranslatorService.running)"Screen capture active" else "Screen capture · requested on start",13)
            label("Overlay  ·  "+if(permission())"Allowed" else "Permission needed",14,cyan)
            if(!permission())action("Allow overlay"){overlaySettings()}
            action(if(TranslatorService.running)"Stop translator" else "Start translator",true){
                if(TranslatorService.running){
                    stopService(Intent(this@MainActivity,TranslatorService::class.java))
                    page.postDelayed({render()},400)
                }else if(!permission())overlaySettings()
                else capture.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
            }
        }
        tones()
        card("Quick controls"){
            row {action("Scan zone"){render(4)};action("Subtitle style"){render(3)}}
            label("Tap the bubble to translate. Hold to switch AUTO / TAP. Use the eye to pause.")
        }
    }
    private fun appearance(){
        card("Glass theme"){
            row { listOf("dark","white","blue").forEach { k->
                action(k.replaceFirstChar{it.uppercase()},str("glass_theme","dark")==k){
                    put("glass_theme",k);put("text_color",if(k=="white")"#142344" else "#FFFFFF")
                    put("speaker_color",if(k=="white")"#1453AC" else "#4FC3F7")
                    put("highlight",if(k=="white")"#006452" else cyan);render()
                }
            } }
            slider("Opacity","glass_opacity",10,100,75,"%")
            slider("Font","font_size",11,34,16," sp")
            toggle("Text shadow","text_shadow",true)
        }
        card("Dialogue colors"){
            listOf("text_color" to "Dialogue","speaker_color" to "Speaker","highlight" to "Names").forEach { (key,t)->
                label(t)
                row { listOf("#FFFFFF","#4FC3F7",cyan,"#FFCF70","#FF92C3","#142344","#006452").forEach { color->
                    action(if(str(key)==color)"✓" else ""){put(key,color);render()}.apply {
                        background=glass(color,color,18);setTextColor(if(color=="#142344"||color=="#006452")Color.WHITE else Color.BLACK)
                        contentDescription="$t $color"
                    }
                } }
            }
            action("Reset appearance"){
                val e=prefs.edit()
                "glass_theme glass_opacity font_size text_color speaker_color highlight text_shadow".split(" ").forEach{e.remove(it)}
                e.apply();render()
            }
        }
    }
    private fun keys(){
        card("Gemini models"){
            field("Preferred model","preferred",GeminiTranslator.primary)
            field("Fallback model","fallback",GeminiTranslator.secondary)
            toggle("Automatic API key failover","failover",true)
            toggle("Allow Google Translate when no keys are saved","free",false)
            label("Paste your AI Studio API key only. Google already links each key to its Cloud project, so no Project ID is needed. Use keys from different projects only if you want separate quota pools; keys from one project may share quotas.")
            action("Test all keys",true){test((0..2).toList())}
        }
        listOf("Primary API Key","Backup API Key 1","Backup API Key 2").forEachIndexed { i,title->
            card(title){
                val saved=vault.hasKey(i)
                label(if(saved)"API key saved  ·••••••••" else "No API key saved")
                label(vault.status(i),14,cyan)
                row {
                    action(if(saved)"Replace" else "Add API key",true){editKey(i)}
                    if(saved){
                        action("Test"){test(listOf(i))}
                        action("Remove"){android.app.AlertDialog.Builder(this@MainActivity)
                            .setMessage("Remove $title?").setNegativeButton("Cancel",null)
                            .setPositiveButton("Remove"){_,_->vault.remove(i);render()}.show()}
                    }
                }
            }
        }
    }
    private fun editKey(i:Int){
        val body=column().apply {setPadding(dp(20),dp(10),dp(20),dp(8))}
        val key=EditText(this).apply {
            hint="Paste Gemini API key"
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSaveEnabled=false
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            transformationMethod=object:android.text.method.PasswordTransformationMethod(){
                override fun getTransformation(source:CharSequence,view:View):CharSequence=object:CharSequence{
                    override val length get()=source.length
                    override fun get(index:Int)='•'
                    override fun subSequence(startIndex:Int,endIndex:Int)="•".repeat(endIndex-startIndex)
                    override fun toString()="•".repeat(length)
                }
            }
        }
        body.attach(key)
        val title=listOf("Primary API Key","Backup API Key 1","Backup API Key 2")[i]
        val dialog=android.app.AlertDialog.Builder(this).setTitle(title).setView(body)
            .setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        dialog.getButton(-1).setOnClickListener {
            runCatching {vault.save(i,key.text.toString().trim())}
                .onSuccess {key.text.clear();dialog.dismiss();render()}
                .onFailure {note("Check API key format. The key must be unique and Android Keystore must be available.")}
        }
    }
    private fun test(ids:List<Int>){
        note("Testing saved API keys…")
        scope.launch {
            for(i in ids) if(vault.hasKey(i)){
                try {GeminiTranslator.test(vault,prefs,i)}
                catch(e:CancellationException){throw e}
                catch(_:Exception){note("Unable to test API key")}
                if(tab==2)render()
            }
        }
    }
    private val defaults=mapOf<String,Any>(
        "source" to "Auto","target_lang" to "Burmese","characters" to "","protected_names" to "KO Kyaw, Sky, Annie, Your Thoughts",
        "glossary_rules" to "","tone_mode" to "vn","memory" to true,"novel_mode" to false,"scrollable_box" to false,
        "glass_theme" to "dark","glass_opacity" to 75,"font_size" to 16,"text_color" to "#FFFFFF",
        "highlight" to "#61F3DB","speaker_color" to "#4FC3F7","text_shadow" to true,"use_scan_zone" to false,
        "adaptive" to true,"filter" to true,"watch_interval_ms" to 450,"manual" to false,
        "preferred" to GeminiTranslator.primary,"fallback" to GeminiTranslator.secondary,"failover" to true,"free" to false
    )
    private fun backup(restore:Boolean){
        val cb=getSystemService(ClipboardManager::class.java)
        if(!restore){
            val json=JSONObject()
            defaults.forEach { (k,d)->json.put(k,prefs.all[k]?:d) }
            cb.setPrimaryClip(ClipData.newPlainText("Translator settings",json.toString()))
            note("Settings copied, excluding credentials");return
        }
        runCatching {
            val json=JSONObject(cb.primaryClip!!.getItemAt(0).text.toString())
            val edit=prefs.edit()
            require(defaults.keys.any { json.has(it) })
            defaults.forEach { (k,v)->if(json.has(k))when(v){
                is String->{
                    val s=json.getString(k)
                    if(k.endsWith("_color")||k=="highlight")Color.parseColor(s)
                    edit.putString(k,s)
                }
                is Boolean->edit.putBoolean(k,json.getBoolean(k))
                is Int->edit.putInt(k,json.getInt(k).coerceIn(when(k){
                    "font_size"->11..34
                    "glass_opacity"->10..100
                    else->250..2000
                }))
            }}
            edit.apply();render();note("Settings restored")
        }.onFailure {note("Invalid settings clipboard")}
    }
    private fun tools(){
        card("On-device OCR · Latin"){
            toggle("Start in manual scan mode","manual")
            toggle("Adaptive scan interval","adaptive",true)
            slider("Base interval","watch_interval_ms",250,2000,450," ms")
            toggle("Filter menu text","filter",true)
            toggle("Custom scan zone","use_scan_zone")
            label("Unlock the overlay to drag and resize the subtitle or scan zone. Lock again to scan.")
            if(!bool("novel_mode"))toggle("Scrollable game box · disables touch-through","scrollable_box")
            else label("Novel mode uses scrolling. Select Game on Home for touch-through.")
        }
        card("Reader & history"){
            label("During capture, use the floating book for Reader View and the history button for the last 25 translations. Reader supports copy and font controls.")
            action("Clear translation cache"){TranslatorService.clearCache();note("Cache cleared")}
            action("Copy settings backup"){backup(false)}
            action("Restore from clipboard"){backup(true)}
        }
        card("Permissions"){
            action(if(permission())"Overlay allowed · manage" else "Allow display over apps"){overlaySettings()}
            if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=0)
                action("Allow notifications"){requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),1)}
            action("App information"){startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))}
            label("Screen capture needs consent for every session. Only extracted text and translation context leave this device. Pause before opening private content.")
        }
    }
}
