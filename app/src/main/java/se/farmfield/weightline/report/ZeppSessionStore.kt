package se.farmfield.weightline.report

import android.content.Context
import org.json.JSONObject
import se.farmfield.weightline.zepp.ZeppSession

/** Token-only persistence. The Zepp password is never saved. */
class ZeppSessionStore(context: Context) {
    private val secure = SecureTokenStore(context.applicationContext)
    fun load(): ZeppSession? = runCatching {
        val json = JSONObject(secure.get("zepp_web_session_v1"))
        ZeppSession(json.getString("token"), json.getString("user_id"), json.getString("country"))
    }.getOrNull()
    fun save(session: ZeppSession) = secure.put("zepp_web_session_v1", JSONObject()
        .put("token", session.token).put("user_id", session.userId).put("country", session.country).toString())
    fun clear() = secure.remove("zepp_web_session_v1")
}
