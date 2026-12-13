package com.personal.gametranslator

import java.text.BreakIterator
import java.util.Locale

object TranslationPolicy {
    enum class Action { ACCEPT, RETRY, NEXT, INVALID, DENIED, REQUEST }
    fun action(code:Int)=when(code){
        200->Action.ACCEPT
        401->Action.INVALID
        403->Action.DENIED
        429->Action.NEXT
        0,500,502,503,504->Action.RETRY
        else->Action.REQUEST
    }
    // Eligibility is rechecked after each response so quota and authentication
    // failures on the first model also apply to fallback models.
    suspend fun <T:Any> route(models:List<String>,projects:List<Int>,enabled:Boolean,
        eligible:(Int)->Boolean, attempt:suspend (String,Int)->T?):T? {
        val slots=if(enabled)projects else projects.take(1)
        for(model in models) for(slot in slots) {
            if(eligible(slot))attempt(model,slot)?.let{return it}
        }
        return null
    }
    fun sentences(paragraph:String):List<String>{
        val it=BreakIterator.getSentenceInstance(Locale.ENGLISH)
        it.setText(paragraph)
        val result=mutableListOf<String>()
        var start=it.first()
        var end=it.next()
        while(end!=BreakIterator.DONE){
            var s=paragraph.substring(start,end).trim()
            while(s.length>1200){
                val split=s.lastIndexOf(' ',1200).takeIf{it>400} ?: if(s[1199].isHighSurrogate())1199 else 1200
                result.add(s.take(split))
                s=s.drop(split).trimStart()
            }
            if(s.isNotEmpty())result.add(s)
            start=end
            end=it.next()
        }
        return result
    }
    fun complete(input:List<String>,output:List<String>,reason:String,target:String):Boolean {
        if(reason!="STOP" || input.isEmpty() || input.size!=output.size)return false
        val burmese=target.lowercase() in setOf("burmese","my","myanmar","မြန်မာ")
        var translatedCount=0
        var hasBurmese=false
        for((s,t) in input.zip(output)){
            val cleanT=t.trim()
            val cleanS=s.trim()
            if(cleanT.isBlank())return false
            if(Regex("(?i)^(error\\b|request failed|translation failed|sorry, i can|i cannot translate)").containsMatchIn(cleanT))return false
            if(burmese && cleanT.any { it in '\u1000'..'\u109f' })hasBurmese=true
            if(!cleanT.equals(cleanS,true)){
                if(cleanT.length<cleanS.length/6)return false
                translatedCount++
            } else {
                val words=cleanS.split(Regex("\\s+")).filter { word->word.any { it.isLetter() } }
                val isHandleOrUrl=cleanS.startsWith("@") || cleanS.contains("http",true) || cleanS.contains(".com",true)
                if(!isHandleOrUrl && words.size>=4)return false
            }
        }
        return translatedCount>0 && (!burmese || hasBurmese)
    }
    fun cacheKey(text:String,settings:Map<String,*>,context:List<*>):String {
        val digest=java.security.MessageDigest.getInstance("SHA-256")
        fun append(s:String){digest.update("${s.length}:$s".toByteArray())}
        append(text)
        settings.toSortedMap().forEach { (k,v)->append(k);append(v.toString()) }
        context.forEach { append(it.toString()) }
        return digest.digest().joinToString(""){"%02x".format(it)}
    }
}
