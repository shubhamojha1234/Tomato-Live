package live.tomato;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class ToolTest {
  @Test
  void noLiveCoordinatesAfterDelivery() {
    var gps = mock(Locations.class);
    var tools = new OrderTools(mock(OrderStore.class), gps, mock(Db.class), 22);
    Map<String, Object> order = Map.of("status", "DELIVERED", "rider_id", "abc");
    assertNull(tools.getRiderLocation(order));
    verifyNoInteractions(gps);
    assertEquals(0, tools.getDeliveryETA(order, null));
  }
}
