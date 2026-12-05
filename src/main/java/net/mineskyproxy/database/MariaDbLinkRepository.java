package net.mineskyproxy.database;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import net.mineskyproxy.config.DatabaseSettings;
import net.mineskyproxy.discord.model.DiscordLink;
import org.slf4j.Logger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class MariaDbLinkRepository {

    private static final String SCHEMA = """
            CREATE TABLE IF NOT EXISTS discord_links (
                player_uuid VARCHAR(36) NOT NULL PRIMARY KEY,
                latest_nickname VARCHAR(32) NOT NULL,
                discord_id VARCHAR(32) NOT NULL DEFAULT '',
                discord_tag VARCHAR(64) NOT NULL DEFAULT '',
                status VARCHAR(8) NOT NULL DEFAULT 'nv',
                updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                INDEX idx_discord_links_discord_id (discord_id),
                INDEX idx_discord_links_status (status)
            )
            """;

    private final Logger logger;
    private HikariDataSource dataSource;

    public MariaDbLinkRepository(Logger logger) {
        this.logger = logger;
    }

    public boolean isEnabled() {
        return dataSource != null && !dataSource.isClosed();
    }

    public void connect(DatabaseSettings settings) {
        if (!settings.isMariaEnabled()) {
            logger.info("[MariaDB] Persistencia central desabilitada na configuracao.");
            return;
        }
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:mariadb://" + settings.getMariaHost() + ":" + settings.getMariaPort()
                + "/" + settings.getMariaDatabase() + "?useSSL=false&allowPublicKeyRetrieval=true");
        config.setUsername(settings.getMariaUsername());
        config.setPassword(settings.getMariaPassword());
        config.setMaximumPoolSize(Math.max(2, settings.getMariaPoolSize()));
        config.setPoolName("MineSkyProxy-MariaDB");
        config.setConnectionTestQuery("SELECT 1");

        dataSource = new HikariDataSource(config);
        initSchema();
        logger.info("[MariaDB] Pool HikariCP conectado em {}/{}", settings.getMariaHost(), settings.getMariaDatabase());
    }

    private void initSchema() {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(SCHEMA);
        } catch (SQLException e) {
            logger.error("[MariaDB] Falha ao criar schema discord_links", e);
        }
    }

    public Connection openConnection() throws SQLException {
        if (!isEnabled()) {
            throw new SQLException("MariaDB desabilitado");
        }
        return dataSource.getConnection();
    }

    public void shutdown() {
        if (dataSource != null) {
            dataSource.close();
            dataSource = null;
        }
    }

    public Optional<DiscordLink> findByUuid(UUID uuid) {
        if (!isEnabled() || uuid == null) {
            return Optional.empty();
        }
        String sql = "SELECT player_uuid, latest_nickname, discord_id, discord_tag, status FROM discord_links WHERE player_uuid = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
            }
        } catch (SQLException e) {
            logger.warn("[MariaDB] Erro ao buscar vinculo por UUID {}: {}", uuid, e.getMessage());
        }
        return Optional.empty();
    }

    public Optional<DiscordLink> findByDiscordId(String discordId) {
        if (!isEnabled() || discordId == null || discordId.isBlank()) {
            return Optional.empty();
        }
        String sql = """
                SELECT player_uuid, latest_nickname, discord_id, discord_tag, status
                FROM discord_links
                WHERE discord_id = ? AND status = 'v'
                LIMIT 1
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, discordId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
            }
        } catch (SQLException e) {
            logger.warn("[MariaDB] Erro ao buscar vinculo por Discord ID {}: {}", discordId, e.getMessage());
        }
        return Optional.empty();
    }

    public List<DiscordLink> findAllLinked() {
        if (!isEnabled()) {
            return List.of();
        }
        String sql = "SELECT player_uuid, latest_nickname, discord_id, discord_tag, status FROM discord_links WHERE status = 'v'";
        List<DiscordLink> result = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(mapRow(rs));
            }
        } catch (SQLException e) {
            logger.warn("[MariaDB] Erro ao listar vinculos: {}", e.getMessage());
        }
        return result;
    }

    public boolean upsert(DiscordLink link) {
        if (!isEnabled() || link == null || link.getPlayerUuid() == null) {
            return false;
        }
        String sql = """
                INSERT INTO discord_links (player_uuid, latest_nickname, discord_id, discord_tag, status)
                VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    latest_nickname = VALUES(latest_nickname),
                    discord_id = VALUES(discord_id),
                    discord_tag = VALUES(discord_tag),
                    status = VALUES(status)
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, link.getPlayerUuid().toString());
            ps.setString(2, safeNick(link.getLatestNickname()));
            ps.setString(3, link.getDiscordId() == null ? "" : link.getDiscordId());
            ps.setString(4, link.getDiscordTag() == null ? "" : link.getDiscordTag());
            ps.setString(5, link.getStatus() == null ? "nv" : link.getStatus());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.warn("[MariaDB] Falha ao gravar vinculo {}: {}", link.getPlayerUuid(), e.getMessage());
            return false;
        }
    }

  private static String safeNick(String nick) {
        return nick == null ? "" : nick.toLowerCase();
    }

    private static DiscordLink mapRow(ResultSet rs) throws SQLException {
        return new DiscordLink(
                UUID.fromString(rs.getString("player_uuid")),
                rs.getString("latest_nickname"),
                rs.getString("discord_id"),
                rs.getString("discord_tag"),
                rs.getString("status")
        );
    }
}