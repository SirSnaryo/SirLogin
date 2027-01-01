package xyz.sirsnaryo.sirlogin.storage;

public record Account(String name, String hash, boolean premium, String registerIp, String lastIp, long lastLogin,
                      String totp, String recovery) {

    public Account loggedIn(String actualName, String ip, String newHash) {
        return new Account(actualName, newHash, premium, registerIp, ip, System.currentTimeMillis(), totp, recovery);
    }

    public Account withHash(String newHash) {
        return new Account(name, newHash, premium, registerIp, lastIp, lastLogin, totp, recovery);
    }

    public Account withPremium(boolean value) {
        return new Account(name, hash, value, registerIp, lastIp, lastLogin, totp, recovery);
    }

    public Account withSecurity(String newTotp, String newRecovery) {
        return new Account(name, hash, premium, registerIp, lastIp, lastLogin, newTotp, newRecovery);
    }

    public Account withoutSession() {
        return new Account(name, hash, premium, registerIp, lastIp, 1, totp, recovery);
    }
}
