package ru.alexpro.mobile

import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.*
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.io.IOException

class CloudReplyTest {
    private fun response(type:String, body:ResponseBody):Response=Response.Builder()
        .request(Request.Builder().url("https://example.com").build())
        .protocol(Protocol.HTTP_1_1).code(200).message("OK")
        .header("Content-Type",type).body(body).build()
    private fun decode(type:String,s:String):String?=response(type,s.toResponseBody(type.toMediaType())).use{CloudReply.decode(it){false}}

    @Test fun ordinaryJsonPreservesUtf8(){
        assertEquals("Привет 🌍",decode("application/json","""{"answer":"Привет 🌍","done":true}"""))
    }
    @Test fun legacySseCompletesOnlyWithDone(){
        assertEquals("Привет",decode("text/event-stream","data: {\"delta\":\"При\"}\n\ndata: {\"delta\":\"вет\"}\n\ndata: {\"done\":true}\n\n"))
    }
    @Test fun truncatedSseIsNotDelivered(){
        assertThrows(IOException::class.java){decode("text/event-stream","data: {\"delta\":\"часть\"}\n\n")}
    }
    @Test fun incompleteJsonIsNotDelivered(){
        assertThrows(IOException::class.java){decode("application/json","""{"answer":"часть","done":false}""")}
        assertThrows(IOException::class.java){decode("application/json","""{"answer":"часть""")}
    }
    @Test fun actualBodyIoFailureCanRecoverBySavedReply(){
        val source=object:Source{
            var first=true
            override fun read(sink:Buffer,byteCount:Long):Long{
                if(!first)throw IOException("connection reset")
                first=false
                val part="""{"answer":"часть""".toByteArray()
                sink.write(part)
                return part.size.toLong()
            }
            override fun timeout():Timeout=Timeout.NONE
            override fun close(){}
        }.buffer()
        val body=object:ResponseBody(){
            override fun contentType()="application/json".toMediaType()
            override fun contentLength()=-1L
            override fun source()=source
        }
        assertThrows(IOException::class.java){response("application/json",body).use{CloudReply.decode(it){false}}}
        assertEquals("Полный ответ",CloudReply.completed(JSONObject("""{"state":"done","answer":"Полный ответ","done":true}""")))
    }
    @Test fun onlyTwoConsecutiveMissingReadsMayReplaySameId(){
        val p=CloudRecoveryPolicy(true)
        assertFalse(p.observe("missing"));assertFalse(p.observe(null));assertFalse(p.observe("missing"));assertTrue(p.observe("missing"))
        val pending=CloudRecoveryPolicy(true)
        assertFalse(pending.observe("pending"));assertFalse(pending.observe("missing"));assertFalse(pending.observe("missing"))
        val last=CloudRecoveryPolicy(false)
        assertFalse(last.observe("missing"));assertFalse(last.observe("missing"))
    }
}
