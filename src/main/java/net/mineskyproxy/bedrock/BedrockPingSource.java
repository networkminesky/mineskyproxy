package net.mineskyproxy.bedrock;

import java.util.UUID;

/**
 * Fonte de ping de jogadores Bedrock. Retorna {@code <= 0} quando o jogador
 * não é Bedrock ou o ping não está disponível.
 */
public interface BedrockPingSource {

    int ping(UUID uuid);
}
