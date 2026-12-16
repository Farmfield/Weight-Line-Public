package se.farmfield.weightline.report;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import org.json.JSONArray;

final class ChatGptProtocol {
    private ChatGptProtocol() { }
    static String oauthErrorCode(String body) {
        try {
            JSONObject json = new JSONObject(body);
            String code = json.optString("error", "");
            if (json.optJSONObject("error") != null) code = json.getJSONObject("error").optString("code", "");
            return java.util.Arrays.asList("invalid_grant", "invalid_client", "invalid_scope", "invalid_request", "unauthorized_client", "access_denied", "server_error", "temporarily_unavailable").contains(code) ? code : "";
        } catch (Exception ignored) { return ""; }
    }
    /** Never show exception messages: they may contain tokens or callback URLs. */
    static String operationFailure(String stage, Exception failure) {
        String detail;
        if (failure instanceof java.net.SocketTimeoutException) detail = "The request timed out.";
        else if (failure instanceof java.net.UnknownHostException) detail = "The server name could not be resolved.";
        else if (failure instanceof javax.net.ssl.SSLException) detail = "The secure connection could not be established.";
        else if (failure instanceof java.security.GeneralSecurityException) detail = "The device could not read or protect the saved credential.";
        else if (failure instanceof java.io.IOException) detail = "A network or connection error occurred.";
        else detail = "An unexpected response or device error occurred.";
        return "ChatGPT failed while " + stage + ": " + detail + " [" + failure.getClass().getSimpleName() + "]";
    }
    static void writeCallbackResponse(java.io.OutputStream out, boolean accepted) {
        String body = accepted ? "Authorization response received. Return to Weight Line Public to finish sign-in. This page does not confirm that app sign-in succeeded." : "Invalid request.";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String headers = "HTTP/1.1 " + (accepted ? "200 OK" : "400 Bad Request") + "\r\nContent-Type: text/plain; charset=utf-8\r\nCache-Control: no-store\r\nContent-Security-Policy: default-src 'none'\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\nContent-Length: " + bytes.length + "\r\n\r\n";
        try { out.write(headers.getBytes(StandardCharsets.US_ASCII)); out.write(bytes); out.flush(); }
        catch (java.io.IOException browserClosed) { /* Browser acknowledgement must not abort the OAuth code exchange. */ }
    }
    static String selectModel(JSONArray models, String preferred) throws Exception {
        String selected = null; int best = Integer.MAX_VALUE;
        if (models != null) for (int i = 0; i < models.length(); i++) {
            JSONObject item = models.optJSONObject(i);
            if (item == null || !"list".equals(item.optString("visibility"))) continue;
            String slug = item.optString("slug");
            if (slug.isEmpty()) continue;
            if (!preferred.isEmpty() && preferred.equals(slug)) return slug;
            String lower = slug.toLowerCase(java.util.Locale.ROOT);
            int rank = lower.equals("gpt-6.2-sol") ? 0 : lower.equals("gpt-6.1-sol") ? 1 : lower.equals("gpt-6.1-terra") ? 2 : lower.contains("sol") ? 3 : lower.contains("terra") ? 4 : lower.contains("astra") ? 8 : lower.contains("mini") || lower.contains("luna") ? 9 : 6;
            if (rank < best) { selected = slug; best = rank; }
        }
        if (!preferred.isEmpty()) throw new Exception("The selected ChatGPT model is unavailable. Clear the model preference or list available models.");
        return selected;
    }
    static String reportReasoning(String model) {
        String lower = model.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("gpt-6") && lower.contains("terra")) return "high";
        if (lower.startsWith("gpt-6") || lower.startsWith("gpt-5") || lower.startsWith("o3") || lower.startsWith("o4")) return "medium";
        return "model default";
    }
    static Map<String,String> callback(String target, String expectedState) throws Exception {
        URI uri = new URI(target);
        if (uri.isAbsolute() || !"/auth/callback".equals(uri.getPath()) || uri.getRawQuery()==null || uri.getRawFragment()!=null) throw new Exception("Invalid callback");
        Map<String,String> params = new HashMap<>();
        for (String part:uri.getRawQuery().split("&",-1)) {
            String[] pair=part.split("=",2); String key=URLDecoder.decode(pair[0],"UTF-8"); String value=URLDecoder.decode(pair.length==2?pair[1]:"","UTF-8");
            if (params.containsKey(key)) throw new Exception("Duplicate parameter"); params.put(key,value);
        }
        String state=params.get("state");
        if (state==null || !MessageDigest.isEqual(state.getBytes(StandardCharsets.UTF_8), expectedState.getBytes(StandardCharsets.UTF_8))) throw new Exception("Invalid state");
        return params;
    }
    static JWTClaimsSet verify(SignedJWT jwt, RSAKey key, String client, String nonce, long now) throws Exception {
        if (!JWSAlgorithm.RS256.equals(jwt.getHeader().getAlgorithm()) || jwt.getHeader().getKeyID()==null || !jwt.getHeader().getKeyID().equals(key.getKeyID())) throw new Exception("Invalid signing header");
        if (key.toRSAPublicKey().getModulus().bitLength()<2048 || !jwt.verify(new RSASSAVerifier(key.toRSAPublicKey()))) throw new Exception("Invalid signature");
        JWTClaimsSet c=jwt.getJWTClaimsSet();
        if (!"https://auth.openai.com".equals(c.getIssuer()) || !c.getAudience().contains(client)
            || (c.getAudience().size()>1 && !client.equals(c.getStringClaim("azp")))
            || c.getExpirationTime()==null || c.getExpirationTime().getTime()<=now-5000
            || c.getIssueTime()==null || c.getIssueTime().getTime()>now+5000
            || (c.getNotBeforeTime()!=null && c.getNotBeforeTime().getTime()>now+5000)
            || !nonce.equals(c.getStringClaim("nonce")) || c.getSubject()==null || c.getSubject().isEmpty()) throw new Exception("Invalid identity");
        return c;
    }
    static String completedText(String stream) throws Exception {
        boolean complete=false; StringBuilder text=new StringBuilder();
        StringBuilder data=new StringBuilder();
        for (String line:(stream+"\n\n").split("\\r?\\n",-1)) {
            if (line.isEmpty()) {
                if (data.length()>0) {
                    String value=data.toString(); data.setLength(0);
                    if (value.equals("[DONE]")) continue;
                    JSONObject event=new JSONObject(value); String type=event.optString("type");
                    if (type.equals("response.failed") || type.equals("response.incomplete") || type.equals("error")) throw new Exception("Response failed");
                    if (type.equals("response.output_text.delta")) { text.append(event.optString("delta")); if(text.length()>16384) throw new Exception("Reply too long"); }
                    if (type.equals("response.completed")) complete=true;
                }
            } else if (line.startsWith("data:")) {
                if(data.length()>0) data.append('\n'); String value=line.substring(5); if(value.startsWith(" ")) value=value.substring(1); data.append(value);
            }
        }
        if(!complete || text.toString().trim().isEmpty()) throw new Exception("Response incomplete");
        return text.toString().trim();
    }
}
