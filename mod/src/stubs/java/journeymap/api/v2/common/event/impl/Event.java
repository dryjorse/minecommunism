package journeymap.api.v2.common.event.impl;

import java.util.function.Consumer;

public interface Event<T> { void subscribe(String modId, Consumer<T> listener); }
