package com.minecolonies.api.colony.modules;

public interface IModuleContainer<T> { default <T2 extends T> java.util.List<T2> getModulesByType(Class<T2> type) { throw new AssertionError(); } default <T2 extends T> T2 getModule(Class<T2> type) { throw new AssertionError(); } }
