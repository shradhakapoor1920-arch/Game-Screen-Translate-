package com.personal.gametranslator

import org.junit.Assert.*
import org.junit.Test
import com.personal.gametranslator.TranslationPolicy.Action.*

class PolicyTest {
    private val policy=TranslationPolicy
    @Test fun codes(){
        assertEquals(NEXT,policy.action(429))
        assertEquals(INVALID,policy.action(401))
        assertEquals(DENIED,policy.action(403))
        assertEquals(REQUEST,policy.action(400))
        for(code in listOf(0,500,503))assertEquals(RETRY,policy.action(code))
    }
    @Test fun completeness(){
        val input=listOf("Come.","Now!")
        val output=listOf("လာပါ။","အခု!")
        assertTrue(policy.complete(input,output,"STOP","Burmese"))
        assertFalse(policy.complete(input,output,"MAX_TOKENS","Burmese"))
        assertFalse(policy.complete(input,output.take(1),"STOP","Burmese"))
        assertFalse(policy.complete(input,input,"STOP","French"))
        assertFalse(policy.complete(input,listOf("Error","No"),"STOP","French"))
        assertFalse(policy.complete(input,listOf("Come here","Now!"),"STOP","my"))
        assertTrue(policy.complete(listOf("@Gadgetsdata","Xiaomi 18 Pro","The launch date is official."),listOf("@Gadgetsdata","Xiaomi 18 Pro","ထွက်ရှိမည့်ရက်ကို တရားဝင်ကြေညာလိုက်ပါပြီ။"),"STOP","Burmese"))
    }
    @Test fun chunks(){
        val text=("Hello there. "+"x".repeat(4100)+"! Last sentence.")
        val parts=policy.sentences(text)
        assertTrue(parts.all{it.length<=1200})
        assertEquals(text.replace(" ",""),parts.joinToString("").replace(" ",""))
    }
    @Test fun settingsAndMemory(){
        fun key(t:String,g:String,c:String)=policy.cacheKey("Hello",mapOf("tone" to t,"glossary" to g),listOf(c))
        val old=key("vn","one","A")
        assertEquals(old,key("vn","one","A"))
        assertNotEquals(old,key("rpg","one","A"))
        assertNotEquals(old,key("vn","two","A"))
        assertNotEquals(old,key("vn","one","B"))
    }
    @Test fun failover()=kotlinx.coroutines.runBlocking {
        val seen=mutableListOf<String>()
        val excluded=mutableSetOf<Int>()
        val result=policy.route(listOf("main","backup"),listOf(0,1,2),true,{it !in excluded}){model,i->
            seen.add("$model$i")
            val code=when(i){0->429;1->401;else->if(model=="main")400 else 200}
            when(policy.action(code)){
                NEXT,INVALID->{excluded.add(i);null}
                ACCEPT->"translated"
                else->null
            }
        }
        assertEquals(listOf("main0","main1","main2","backup2"),seen)
        assertEquals("translated",result)
    }
    @Test fun failoverOff()=kotlinx.coroutines.runBlocking {
        val seen=mutableListOf<Int>()
        val result=policy.route<String>(listOf("main"),listOf(0,1,2),false,{true}){_,i->seen.add(i);null}
        assertNull(result)
        assertEquals(listOf(0),seen)
    }
}
