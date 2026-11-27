package net.mineskyproxy.config;

public final class DatabaseSettings {

    private final boolean mariaEnabled;
    private final String mariaHost;
    private final int mariaPort;
    private final String mariaDatabase;
    private final String mariaUsername;
    private final String mariaPassword;
    private final int mariaPoolSize;

    private final boolean mainframeEnabled;

    public DatabaseSettings(
            boolean mariaEnabled,
            String mariaHost,
            int mariaPort,
            String mariaDatabase,
            String mariaUsername,
            String mariaPassword,
            int mariaPoolSize,
            boolean mainframeEnabled
    ) {
        this.mariaEnabled = mariaEnabled;
        this.mariaHost = mariaHost;
        this.mariaPort = mariaPort;
        this.mariaDatabase = mariaDatabase;
        this.mariaUsername = mariaUsername;
        this.mariaPassword = mariaPassword;
        this.mariaPoolSize = mariaPoolSize;
        this.mainframeEnabled = mainframeEnabled;
    }

    public boolean isMariaEnabled() {
        return mariaEnabled;
    }

    public String getMariaHost() {
        return mariaHost;
    }

    public int getMariaPort() {
        return mariaPort;
    }

    public String getMariaDatabase() {
        return mariaDatabase;
    }

    public String getMariaUsername() {
        return mariaUsername;
    }

    public String getMariaPassword() {
        return mariaPassword;
    }

    public int getMariaPoolSize() {
        return mariaPoolSize;
    }

    public boolean isMainframeEnabled() {
        return mainframeEnabled;
    }
}