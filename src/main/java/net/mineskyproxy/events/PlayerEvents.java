package net.mineskyproxy.events;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.event.proxy.ProxyPingEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.ServerPing;
import net.mineskyproxy.MineSkyProxy;
import net.mineskyproxy.managers.TellManager;
import net.mineskyproxy.managers.VanishManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
public class PlayerEvents {

    /** Limite vanilla de nomes no hover da lista de servidores. */
    private static final int PING_SAMPLE_LIMIT = 12;

    @Subscribe
    public void onJoin(PostLoginEvent e) {
        Player p = e.getPlayer();

        MineSkyProxy instance = MineSkyProxy.getInstance();
        if (instance != null && instance.getDiscordService() != null) {
            instance.getServer().getScheduler()
                    .buildTask(instance, () -> instance.getDiscordService().getCache().loadPlayerProfile(p.getUniqueId()))
                    .schedule();
        }

        if (p.hasPermission("minesky.spy")) {
            TellManager.getSpy(p.getUniqueId(), spyAtivado -> {
                if (spyAtivado && p.isActive()) {
                    TellManager.addPlayer(p.getUniqueId());
                }
            });
        }
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent e) {
        MineSkyProxy instance = MineSkyProxy.getInstance();
        if (instance != null && instance.getDiscordService() != null) {
            instance.getDiscordService().getCache().invalidate(e.getPlayer().getUniqueId());
        }
    }

    @Subscribe
    public void onServerConnected(ServerConnectedEvent e) {
        if (e.getServer().getServerInfo().getName().equalsIgnoreCase(MineSkyProxy.getInstance().getConfig().getSurvivalServer())) {
            MineSkyProxy.getInstance().getRewardManager().flushPendingRewards();
        }
    }

    @Subscribe
    public void onProxyPing(ProxyPingEvent event) {
        MineSkyProxy instance = MineSkyProxy.getInstance();
        if (instance == null) {
            return;
        }

        VanishManager vanishManager = instance.getVanishManager();
        if (vanishManager == null) {
            return;
        }

        ServerPing ping = event.getPing();
        if (ping.getPlayers().isEmpty()) {
            return;
        }

        ProxyServer proxy = instance.getServer();
        List<Player> visiblePlayers = new ArrayList<>();
        for (Player player : proxy.getAllPlayers()) {
            if (!vanishManager.isVanished(player.getUniqueId())) {
                visiblePlayers.add(player);
            }
        }

        int visibleCount = visiblePlayers.size();
        Collections.shuffle(visiblePlayers);
        List<ServerPing.SamplePlayer> sample = buildPingSample(visiblePlayers, visibleCount);

        ServerPing.Builder builder = ping.asBuilder()
                .onlinePlayers(visibleCount)
                .clearSamplePlayers();
        if (!sample.isEmpty()) {
            builder.samplePlayers(sample);
        }
        event.setPing(builder.build());
    }

    private static List<ServerPing.SamplePlayer> buildPingSample(List<Player> visiblePlayers, int visibleCount) {
        if (visibleCount == 0) {
            return List.of();
        }

        List<ServerPing.SamplePlayer> sample = new ArrayList<>(Math.min(PING_SAMPLE_LIMIT, visibleCount));
        int nameSlots = Math.min(PING_SAMPLE_LIMIT, visibleCount);
        for (int i = 0; i < nameSlots; i++) {
            Player player = visiblePlayers.get(i);
            if (player.getPlayerSettings().isClientListingAllowed()) {
                sample.add(new ServerPing.SamplePlayer(player.getUsername(), player.getUniqueId()));
            } else {
                sample.add(ServerPing.SamplePlayer.ANONYMOUS);
            }
        }
        return sample;
    }

}
