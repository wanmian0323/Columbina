package Columbina.Hyposelenia;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Routes confirmed credentials to the matching original SDK verifier.
 * A Passport account is transient until the SDK's server verification succeeds.
 */
final class QrLoginSdk {
    private final Object loginManager;
    private final Class<?> accountType;
    private final Constructor<?> accountConstructor;
    private final Method passportVerify;
    private final Method setAid, setMid, setToken, setTokenType, setLoginType, getAid, getMid;

    QrLoginSdk(Object loginManager, Class<?> activityType,
               Class<?> accountType, Class<?> callbackType) throws Exception {
        this.loginManager = loginManager;
        this.accountType = accountType;
        passportVerify = loginManager.getClass().getDeclaredMethod("loginVerify", activityType,
                accountType, callbackType, boolean.class);
        passportVerify.setAccessible(true);
        accountConstructor = accountType.getConstructor();
        setAid = accountType.getMethod("setAid", String.class);
        setMid = accountType.getMethod("setMid", String.class);
        setToken = accountType.getMethod("setTokenStr", String.class);
        setTokenType = accountType.getMethod("setTokenType", int.class);
        setLoginType = accountType.getMethod("setLoginType", int.class);
        getAid = accountType.getMethod("getAid");
        getMid = accountType.getMethod("getMid");
    }

    void verify(Object activity, QrLoginProtocol.Credentials credentials, Object callback)
            throws Exception {
        Object account = accountConstructor.newInstance();
        setAid.invoke(account, Integer.toString(credentials.accountId));
        setMid.invoke(account, credentials.mid);
        setToken.invoke(account, credentials.token);
        setTokenType.invoke(account, 1); // Android Passport TOKEN_TYPE_STOKEN.
        setLoginType.invoke(account, 7); // QR_LOGIN.
        // This is the same server verifier used by normal Passport loginCheck.
        // Do not save/select the unverified account or mark it logged in here.
        // Do not retry a rejected stoken as a game_token.
        passportVerify.invoke(loginManager, activity, account, callback, true);
    }

    boolean matchesAccount(int accountId, String mid, Object account) throws Exception {
        return accountType.isInstance(account) &&
                Integer.toString(accountId).equals(getAid.invoke(account)) &&
                !mid.isEmpty() && mid.equals(getMid.invoke(account));
    }
}
