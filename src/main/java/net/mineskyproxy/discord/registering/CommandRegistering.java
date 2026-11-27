package net.mineskyproxy.discord.registering;

import net.mineskyproxy.utils.SimpleCommand;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class CommandRegistering {

    public static final List<SimpleCommand> DISCORD_COMMANDS = Collections.synchronizedList(new ArrayList<>());

    private CommandRegistering() {
    }
}