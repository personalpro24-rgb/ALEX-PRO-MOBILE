package ru.alexpro.mobile

import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Only publish a complete reply; a partial SSE or malformed JSON is recoverable. */
internal object CloudReply {
    fun completed(json: JSONObject): String? =
        json.optString("answer").takeIf { json.optBoolean("done") && it.isNotBlank() && it != "null" }

    fun decode(response: Response, stopped: () -> Boolean): String? {
        val body=response.body ?: throw IOException("Empty reply")
        val source=body.source()
        // Once headers arrive, the complete response is already available on the server.
        // Do not wait another full model timeout for a broken response body.
        // Okio in-memory/test sources use Timeout.NONE, which rejects timeout() calls.
        // Real network sources still receive a bounded read timeout.
        val bodyTimeout = source.timeout()
        if (bodyTimeout !== okio.Timeout.NONE) bodyTimeout.timeout(12,TimeUnit.SECONDS)
        val type=response.header("Content-Type").orEmpty()
        if(type.contains("application/json",ignoreCase=true)){
            val buffer=okio.Buffer()
            while(!stopped()){
                val n=source.read(buffer,8192)
                if(n<0)break
                // Accumulate bytes, not text chunks (a UTF-8 character may span chunks).
                if(buffer.size>524288)throw IOException("Reply too large")
            }
            if(stopped())return null
            return try { completed(JSONObject(buffer.readUtf8())) ?: throw IOException("Incomplete JSON reply") }
            catch(e:org.json.JSONException){throw IOException("Invalid JSON reply",e)}
        }
        if(!type.contains("text/event-stream",ignoreCase=true))throw IOException("Unexpected reply type")
        val answer=StringBuilder()
        var done=false
        while(!stopped()){
            val line=source.readUtf8LineStrict(524288)
            if(!line.startsWith("data:"))continue
            val data=line.substring(5).trim()
            if(data.isEmpty())continue
            if(data=="[DONE]"){done=true;break}
            val json=try{JSONObject(data)}catch(e:org.json.JSONException){throw IOException("Invalid SSE reply",e)}
            if(json.has("error"))throw IOException("SSE reply interrupted")
            val delta=json.optString("delta").ifBlank{json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")?.optString("content").orEmpty()}
            if(delta!="null")answer.append(delta)
            if(answer.length>524288)throw IOException("Reply too large")
            if(json.optBoolean("done")){done=true;break}
        }
        if(stopped())return null
        if(!done||answer.isBlank())throw IOException("Incomplete SSE reply")
        return answer.toString()
    }
}

/** A confirmed in-flight request must never be resubmitted, even if a later read is missing. */
internal class CloudRecoveryPolicy(private val mayReplay: Boolean) {
    var sawPending=false; private set
    private var missing=0
    fun observe(state: String?): Boolean {
        when(state){
            "pending"->{sawPending=true;missing=0}
            "missing"->missing++
            else->missing=0
        }
        return mayReplay && !sawPending && missing>=2
    }
}
