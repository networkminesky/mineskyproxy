package net.mineskyproxy.database;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoCursor;
import com.mongodb.client.model.Filters;
import net.minesky.api.database.PlayerDatabase;
import net.minesky.api.database.UpdatedData;
import net.minesky.core.databridge.callbacks.ErrorType;
import net.minesky.core.databridge.callbacks.SetOneCallback;
import net.mineskyproxy.config.DatabaseSettings;
import net.mineskyproxy.database.mainframe.MainframeRuntime;
import net.mineskyproxy.discord.model.DiscordLink;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Persistencia legada via API oficial do Mainframe ({@link PlayerDatabase}).
 */
public final class MainframeLinkRepository {

    private final Logger logger;
    private MongoCollection<Document> players;
    private boolean active;

    public MainframeLinkRepository(Logger logger) {
        this.logger = logger;
    }

    public boolean isEnabled() {
        return active && players != null;
    }

    public void connect(DatabaseSettings settings) {
        if (!settings.isMainframeEnabled()) {
            logger.info("[Mainframe] Persistencia legada desabilitada na configuracao.");
            active = false;
            return;
        }

        if (!MainframeRuntime.isPlayerDatabaseReady()) {
            logger.warn("[Mainframe] API/PlayerDatabase indisponivel (plugin Mainframe ausente ou MongoDB nao conectado).");
            active = false;
            players = null;
            return;
        }

        players = MainframeRuntime.playersCollection();
        if (players == null) {
            logger.warn("[Mainframe] Nao foi possivel obter a colecao de jogadores via PlayerDatabase.");
            active = false;
            return;
        }

        active = true;
        logger.info("[Mainframe] Dual-write legado ativo via API PlayerDatabase.");
    }

    public void shutdown() {
        active = false;
        players = null;
    }

    public Optional<DiscordLink> findByUuid(UUID uuid) {
        if (!isEnabled() || uuid == null) {
            return Optional.empty();
        }
        try {
            Document document = players.find(Filters.eq("uuid", uuid.toString())).first();
            return mapDocument(document);
        } catch (Throwable t) {
            logger.warn("[Mainframe] Erro ao buscar por UUID {}: {}", uuid, t.getMessage());
            return Optional.empty();
        }
    }

    public Optional<DiscordLink> findByDiscordId(String discordId) {
        if (!isEnabled() || discordId == null || discordId.isBlank()) {
            return Optional.empty();
        }
        try {
            Document document = players.find(Filters.eq("discord.id", discordId)).first();
            return mapDocument(document);
        } catch (Throwable t) {
            logger.warn("[Mainframe] Erro ao buscar por Discord ID {}: {}", discordId, t.getMessage());
            return Optional.empty();
        }
    }

    public List<DiscordLink> findAllLinked() {
        if (!isEnabled()) {
            return List.of();
        }
        Bson filter = Filters.and(
                Filters.eq("discord.status", "v"),
                Filters.ne("discord.id", ""),
                Filters.exists("discord.id")
        );
        List<DiscordLink> result = new ArrayList<>();
        try (MongoCursor<Document> cursor = players.find(filter).iterator()) {
            while (cursor.hasNext()) {
                mapDocument(cursor.next()).ifPresent(result::add);
            }
        } catch (Throwable t) {
            logger.warn("[Mainframe] Erro ao listar vinculos: {}", t.getMessage());
        }
        return result;
    }

    public void upsertLink(DiscordLink link, Consumer<Boolean> onComplete) {
        if (!isEnabled() || link == null || link.getPlayerUuid() == null) {
            if (onComplete != null) {
                onComplete.accept(false);
            }
            return;
        }

        UpdatedData update = new UpdatedData();
        update.add("discord.status", link.getStatus());
        update.add("discord.id", link.getDiscordId() == null ? "" : link.getDiscordId());
        update.add("discord.tag", link.getDiscordTag() == null ? "" : link.getDiscordTag());

        PlayerDatabase.setPlayerData(link.getPlayerUuid().toString(), update, new SetOneCallback() {
            @Override
            public void onSetDone() {
                if (onComplete != null) {
                    onComplete.accept(true);
                }
            }

            @Override
            public void onSetError(ErrorType errorType) {
                logger.warn("[Mainframe] Falha ao gravar vinculo para {}: {}", link.getPlayerUuid(), errorType);
                if (onComplete != null) {
                    onComplete.accept(false);
                }
            }
        });
    }

    public void unlink(UUID uuid, String nickname, Consumer<Boolean> onComplete) {
        if (!isEnabled()) {
            if (onComplete != null) {
                onComplete.accept(false);
            }
            return;
        }

        UpdatedData update = new UpdatedData();
        update.add("discord.status", "nv");
        update.add("discord.id", "");

        String key = uuid.toString();
        PlayerDatabase.setPlayerData(key, update, new SetOneCallback() {
            @Override
            public void onSetDone() {
                if (onComplete != null) {
                    onComplete.accept(true);
                }
            }

            @Override
            public void onSetError(ErrorType errorType) {
                if (nickname != null && !nickname.isBlank()) {
                    PlayerDatabase.setPlayerData(nickname, update, new SetOneCallback() {
                        @Override
                        public void onSetDone() {
                            if (onComplete != null) {
                                onComplete.accept(true);
                            }
                        }

                        @Override
                        public void onSetError(ErrorType ignored) {
                            logger.warn("[Mainframe] Falha ao desvincular {}: {}", uuid, errorType);
                            if (onComplete != null) {
                                onComplete.accept(false);
                            }
                        }
                    });
                } else {
                    logger.warn("[Mainframe] Falha ao desvincular {}: {}", uuid, errorType);
                    if (onComplete != null) {
                        onComplete.accept(false);
                    }
                }
            }
        });
    }

    private Optional<DiscordLink> mapDocument(Document document) {
        if (document == null) {
            return Optional.empty();
        }
        String uuidStr = document.getString("uuid");
        if (uuidStr == null) {
            return Optional.empty();
        }
        UUID uuid;
        try {
            uuid = UUID.fromString(uuidStr);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        Document discord = document.get("discord", Document.class);
        String status = discord == null ? "nv" : discord.getString("status");
        String discordId = discord == null ? "" : String.valueOf(discord.get("id"));
        String tag = discord == null ? "" : discord.getString("tag");
        String nick = document.getString("latest-nickname");

        if ("null".equalsIgnoreCase(discordId)) {
            discordId = "";
        }

        return Optional.of(new DiscordLink(uuid, nick, discordId, tag, status == null ? "nv" : status));
    }
}