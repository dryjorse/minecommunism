package com.ldtteam.blockui;

import com.ldtteam.blockui.views.BOWindow;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class BOScreen extends Screen {
    protected BOScreen(Component title) { super(title); }
    public BOWindow getWindow() { throw new AssertionError(); }
}
