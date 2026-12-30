package xyz.sirsnaryo.sirlogin.storage;

public record Account(String name, String hash, boolean premium, String registerIp, String lastIp, long lastLogin) {

    public Account loggedIn(String ip) {
        return new Account(name, hash, premium, registerIp, ip, System.currentTimeMillis());
    }

    public Account withHash(String newHash) {
        return new Account(name, newHash, premium, registerIp, lastIp, lastLogin);
    }

    public Account withoutSession() {
        return new Account(name, hash, premium, registerIp, lastIp, 0);
    }
}
