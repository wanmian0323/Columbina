package Columbina.Hyposelenia;

import java.net.URI;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Only the official CN account-QR protocol; never logs response bodies. */
final class QrLoginProtocol {
    static final int MAX_RESPONSE = 65536;
    static final long LIFETIME_MS = 180000;

    static final class Failure extends Exception {
        final int code;
        Failure(String message) { this(0, message); }
        Failure(int code, String message) { super(message); this.code = code; }
    }

    static final class Credentials {
        final int accountId;
        final String token, mid;
        private Credentials(int accountId, String token, String mid) {
            this.accountId = accountId;
            this.token = token;
            this.mid = mid;
        }
        @Override public String toString() { return "QrLoginCredentials[redacted]"; }
    }

    static URI endpoint(String base, String operation) throws Failure {
        try {
            URI uri = new URI(base);
            if (!"https".equalsIgnoreCase(uri.getScheme()) ||
                    !"passport-api.mihoyo.com".equals(uri.getHost()) ||
                    uri.getRawUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443) ||
                    uri.getRawQuery() != null || uri.getRawFragment() != null ||
                    !("".equals(uri.getPath()) || "/".equals(uri.getPath())) ||
                    !("createQRLogin".equals(operation) || "queryQRLoginStatus".equals(operation)))
                throw new Failure("当前二维码服务地址不受支持");
            return uri.resolve("/account/ma-cn-passport/app/" + operation);
        } catch (Failure error) {
            throw error;
        } catch (Exception error) {
            throw new Failure("二维码服务地址解析失败");
        }
    }

    static String ticket(JSONObject data) throws Failure {
        try {
            String value = text(data, "url", 4096);
            String ticket = text(data, "ticket", 1024);
            if (!ticket.matches("[A-Za-z0-9_-]{8,1024}"))
                throw new Failure("二维码凭据缺失或无效");
            URI uri = new URI(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) ||
                    !"user.mihoyo.com".equals(uri.getHost()) ||
                    uri.getRawUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443) ||
                    !"/login/qr".equals(uri.getRawFragment()) ||
                    !"/login-platform/mobile.html".equals(uri.getRawPath()) ||
                    uri.getRawQuery() == null)
                throw new Failure("返回的二维码类型暂不支持");
            Map<String, String> values = new HashMap<>();
            for (String part : uri.getRawQuery().split("&")) {
                String[] pair = part.split("=", 2);
                String key = URLDecoder.decode(pair[0], "UTF-8");
                String parameter = URLDecoder.decode(pair.length == 2 ? pair[1] : "", "UTF-8");
                if (values.put(key, parameter) != null) throw new Failure("二维码参数重复");
            }
            if (!ticket.equals(values.get("tk")) || !"1".equals(values.get("token_types")))
                throw new Failure("二维码会话或凭据类型不匹配（T4-C）");
            return ticket;
        } catch (Failure error) {
            throw error;
        } catch (Exception error) {
            throw new Failure("二维码参数解析失败");
        }
    }

    static JSONObject data(JSONObject response) throws Failure {
        try {
            int code = integer(response.opt("retcode"));
            if (code != 0) {
                if (code == -3501) throw new Failure(code, "二维码已过期，请刷新");
                if (code == -3505) throw new Failure(code, "账号所有者已取消登录，请刷新二维码");
                if (code == -3503) throw new Failure(code,
                        "二维码设备信息不一致（-3503），请返回原登录后重试。");
                if (code == -3504) throw new Failure(code, "扫码账号不一致（-3504），请刷新二维码");
                if (code == -3506) throw new Failure(code,
                        "原神要求完成登录安全验证（-3506），请返回原登录并按官方提示操作。");
                throw new Failure(code, "二维码服务返回错误（" + code + "）");
            }
            return response.getJSONObject("data");
        } catch (Failure error) {
            throw error;
        } catch (Exception error) {
            throw new Failure("二维码服务响应格式不受支持");
        }
    }

    /** Copy the game's actual SDK context; never invent a device, client or fingerprint. */
    static Map<String, String> sdkHeaders(Map<?, ?> source, String device, String passportAppId)
            throws Failure {
        Map<String, String> headers = new HashMap<>();
        if (source == null || source.size() > 64)
            throw new Failure("原神登录请求信息尚未就绪，请返回原登录后重试");
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (!(entry.getKey() instanceof String) || !(entry.getValue() instanceof String))
                throw new Failure("原神登录请求信息格式不受支持");
            String name = ((String) entry.getKey()).toLowerCase(Locale.ROOT);
            String value = (String) entry.getValue();
            if (!name.startsWith("x-rpc-")) continue;
            if (!name.matches("[a-z0-9_-]+"))
                throw new Failure("原神登录请求信息格式不受支持");
            if (value.length() > 2048 || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0 ||
                    headers.put(name, value) != null)
                throw new Failure("原神登录请求信息格式不受支持");
        }
        if (device == null || device.isEmpty() || device.length() > 1024 ||
                !device.equals(headers.get("x-rpc-device_id")))
            throw new Failure("原神设备信息已变化，请返回后重新打开扫码登录");
        if (passportAppId == null || passportAppId.isEmpty() ||
                !passportAppId.equals(headers.get("x-rpc-app_id")) ||
                !"hk4e_cn".equals(headers.get("x-rpc-game_biz")))
            throw new Failure("原神登录请求配置不匹配，请返回原登录");
        String client = headers.get("x-rpc-client_type");
        String fingerprint = headers.get("x-rpc-device_fp");
        if (client == null || !client.matches("[1-9][0-9]*") ||
                fingerprint == null || fingerprint.trim().isEmpty())
            throw new Failure("原神设备信息尚未就绪，请稍后重新打开扫码登录");
        return headers;
    }

    static String state(JSONObject data, String passportAppId, String clientType) throws Failure {
        try {
            if (passportAppId == null || !passportAppId.equals(text(data, "app_id", 256)) ||
                    clientType == null ||
                    !clientType.equals(Integer.toString(integer(data.opt("client_type")))))
                throw new Failure("二维码与当前原神登录配置不匹配（T4-Q）");
            String state = text(data, "status", 32);
            if (!"Created".equals(state) && !"Scanned".equals(state) && !"Confirmed".equals(state))
                throw new Failure("二维码已失效或返回未知状态，请刷新（T4-Q）");
            return state;
        } catch (Failure error) {
            throw error;
        } catch (Exception error) {
            throw new Failure("二维码状态解析失败（T4-Q）");
        }
    }

    static Credentials credentials(JSONObject data, String passportAppId, String clientType)
            throws Failure {
        try {
            if (!"Confirmed".equals(state(data, passportAppId, clientType)))
                throw new Failure("账号所有者尚未确认登录");
            JSONObject user = data.getJSONObject("user_info");
            int accountId = integer(user.opt("aid"));
            String mid = text(user, "mid", 256);
            if (accountId <= 0 || mid.isEmpty())
                throw new Failure("扫码结果缺少有效账号信息（T4-P）");
            JSONArray tokens = data.getJSONArray("tokens");
            // The app QR requests only Android Passport STOKEN (1).
            // Web cookies (4) and legacy game tokens (16) cannot enter this verifier.
            if (tokens.length() != 1 ||
                    integer(tokens.getJSONObject(0).opt("token_type")) != 1)
                throw new Failure("扫码结果未返回所需的会话凭据（T4-P）");
            String token = text(tokens.getJSONObject(0), "token", 8192);
            if (token.isEmpty()) throw new Failure("扫码会话凭据为空（T4-P）");
            return new Credentials(accountId, token, mid);
        } catch (Failure error) {
            throw error;
        } catch (Exception error) {
            throw new Failure("扫码登录结果解析失败（T4-P）");
        }
    }

    private static int integer(Object value) throws Failure {
        if (!(value instanceof Integer || value instanceof Long || value instanceof String) ||
                !value.toString().matches("-?(0|[1-9][0-9]{0,9})"))
            throw new Failure("二维码数值字段格式不受支持");
        try { return Integer.parseInt(value.toString()); }
        catch (NumberFormatException error) { throw new Failure("二维码数值字段超出支持范围"); }
    }

    private static String text(JSONObject raw, String key, int maxLength) throws Failure {
        Object value = raw.opt(key);
        if (value == null || value == JSONObject.NULL) return "";
        if (!(value instanceof String)) throw new Failure("扫码凭据字段格式不受支持");
        String text = (String) value;
        if (text.length() > maxLength || (!text.isEmpty() && text.trim().isEmpty()))
            throw new Failure("扫码凭据字段无效");
        for (int i = 0; i < text.length(); i++)
            if (Character.isISOControl(text.charAt(i)))
                throw new Failure("扫码凭据字段无效");
        return text;
    }

    /** Only fixed labels and field-presence flags, never response-derived strings. */
    static String schema(JSONObject data) {
        try {
            JSONArray tokens = data.getJSONArray("tokens");
            JSONObject token = tokens.length() == 1 ? tokens.optJSONObject(0) : null;
            JSONObject user = data.optJSONObject("user_info");
            return "modern payload single_token=" + (tokens.length() == 1) +
                    " session_type=" + (token != null && integer(token.opt("token_type")) == 1) +
                    " token=" + (token != null && token.opt("token") instanceof String) +
                    " user=" + (user != null) +
                    " mid=" + (user != null && user.opt("mid") instanceof String);
        } catch (Exception error) {
            return "payload schema unavailable";
        }
    }

    static String sdkFailure(int code, boolean cancelled) {
        return "原神会话校验" + (cancelled ? "已取消" : "未完成") +
                "（" + code + "，T4-V）。\n可返回原登录，或刷新二维码重试。";
    }
}
