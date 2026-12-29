package journeymap.api.v2.common.event;

import journeymap.api.v2.client.event.MappingEvent;
import journeymap.api.v2.common.event.impl.Event;

public class ClientEventRegistry { public static final Event<MappingEvent> MAPPING_EVENT = stub(); private static <T> T stub() { return null; } }
