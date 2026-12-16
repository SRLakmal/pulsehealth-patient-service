package lk.ousl.pulsehealth;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class DeviceUnitTest {
    @Test
    void canonicalSerialPreservesInteriorSeparatorsAndRemovesPadding() {
        var request = new Api.NewDevice(UUID.randomUUID(), "Monitor", "  sim-i01 29-a  ");
        assertEquals("SIM-I01 29-A", request.canonicalSerial());
    }
}
