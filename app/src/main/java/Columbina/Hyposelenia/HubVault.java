package Columbina.Hyposelenia;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;
import org.json.JSONObject;

/** Credentials stay in the APK sandbox, encrypted with a non-exported AndroidKeyStore key. */
final class HubVault {
    private static final String ALIAS="mihayou-helper-hub-v1";
    private final SharedPreferences prefs;
    HubVault(Context context) { prefs=context.getSharedPreferences("account-vault",Context.MODE_PRIVATE); }
    private SecretKey key() throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(store.containsAlias(ALIAS))return (SecretKey)store.getKey(ALIAS,null);
        // Never replace a key for existing ciphertext, which would silently destroy saved accounts.
        if(prefs.contains("data"))throw new IllegalStateException("账号密钥不可用，请在系统设置中清除本应用数据后重新登录");
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }
    synchronized JSONObject load() throws Exception {
        String saved=prefs.getString("data",null);
        if(saved==null)return new JSONObject().put("accounts",new JSONArray()).put("selected","");
        JSONObject envelope=new JSONObject(saved);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(envelope.getString("iv"),Base64.NO_WRAP)));
        cipher.updateAAD(ALIAS.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return new JSONObject(new String(cipher.doFinal(Base64.decode(envelope.getString("cipher"),Base64.NO_WRAP)),
                java.nio.charset.StandardCharsets.UTF_8));
    }
    synchronized void save(JSONObject data) throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());
        cipher.updateAAD(ALIAS.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        JSONObject envelope=new JSONObject().put("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP))
                .put("cipher",Base64.encodeToString(cipher.doFinal(data.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),Base64.NO_WRAP));
        if(!prefs.edit().putString("data",envelope.toString()).commit())throw new java.io.IOException("账号保存失败，请检查存储空间");
    }
    private static JSONArray copyArray(JSONObject account,String key) throws Exception {
        JSONArray value=account.optJSONArray(key);
        return value==null?new JSONArray():new JSONArray(value.toString());
    }
    static JSONObject publicAccount(JSONObject account) throws Exception {
        return new JSONObject().put("id",account.getString("id")).put("name",account.optString("name"))
                .put("roles",copyArray(account,"roles")).put("results",copyArray(account,"results"))
                .put("updated",account.optLong("updated")).put("community",account.optBoolean("community"))
                .put("hasCommunity",HubAuthApi.hasCommunity(account.optString("cookie")))
                .put("cloud",account.optBoolean("cloud")).put("hasCloud",!account.optString("combo").isEmpty())
                .put("disabled",copyArray(account,"disabled"));
    }
}
