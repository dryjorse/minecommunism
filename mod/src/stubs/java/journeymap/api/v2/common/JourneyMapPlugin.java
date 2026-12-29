package journeymap.api.v2.common;

import java.lang.annotation.*;

@Target(ElementType.TYPE) @Retention(RetentionPolicy.RUNTIME) public @interface JourneyMapPlugin { String apiVersion(); }
