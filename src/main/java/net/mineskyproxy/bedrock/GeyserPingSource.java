package net.mineskyproxy.bedrock;

import org.geysermc.geyser.api.GeyserApi;
import org.geysermc.geyser.api.connection.GeyserConnection;

import java.util.UUID;

/**
 * Implementação baseada diretamente na API do Geyser.
 * Esta classe só deve ser carregada quando a API do Geyser estiver disponível
 * em runtime, para evitar {@link NoClassDefFoundError}.
 */
final class GeyserPingSource implements BedrockPingSource {

    private final GeyserApi api;

    GeyserPingSource() {
        this.api = GeyserApi.api();
    }

    @Override
    public int ping(UUID uuid) {
        if (api == null || uuid == null) {
            return -1;
        }
        GeyserConnection connection = api.connectionByUuid(uuid);
        if (connection == null) {
            return -1;
        }
        return connection.ping();
    }
}
