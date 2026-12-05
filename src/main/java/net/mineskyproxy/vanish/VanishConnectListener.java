package net.mineskyproxy.vanish;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.proxy.server.RegisteredServer;

public final class VanishConnectListener {

    private final VanishCoordinator coordinator;

    public VanishConnectListener(VanishCoordinator coordinator) {
        this.coordinator = coordinator;
    }

    @Subscribe
    public void onPreConnect(ServerPreConnectEvent event) {
        RegisteredServer destination = event.getResult().getServer().orElse(event.getOriginalServer());
        coordinator.onPreConnect(event.getPlayer(), destination);
    }

    @Subscribe
    public void onConnected(ServerConnectedEvent event) {
        coordinator.onConnected(event.getPlayer(), event.getServer());
    }

    @Subscribe
    public void onPostConnect(ServerPostConnectEvent event) {
        event.getPlayer().getCurrentServer().ifPresent(connection ->
                coordinator.onPostConnect(event.getPlayer(), connection));
    }
}
