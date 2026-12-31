package mindustrytool.features.agentapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import arc.math.geom.Point2;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiJson;
import mindustrytool.features.agentapi.services.BlockConfigCodec;
import org.junit.jupiter.api.Test;
import solim.test.ArcTestEnv;

class BlockConfigCodecTest extends ArcTestEnv {

    @Test
    void decodesAndEncodesPointsAndPrimitives() {
        ObjectNode pointNode = AgentApiJson.nodes().objectNode();
        pointNode.put("x", 12);
        pointNode.put("y", 34);
        Point2 encodedPoint = (Point2) BlockConfigCodec.encodeAs("test", Point2.class, pointNode);
        assertEquals(12, encodedPoint.x);
        assertEquals(34, encodedPoint.y);

        Map<?, ?> decodedPoint = (Map<?, ?>) BlockConfigCodec.decode(encodedPoint);
        assertEquals(12, decodedPoint.get("x"));
        assertEquals(34, decodedPoint.get("y"));

        ArrayNode arrayNode = AgentApiJson.nodes().arrayNode();
        arrayNode.add(pointNode);
        Point2[] points = (Point2[]) BlockConfigCodec.encodeAs("node", Point2[].class, arrayNode);
        assertEquals(1, points.length);
        List<?> decodedPoints = (List<?>) BlockConfigCodec.decode(points);
        assertEquals(1, decodedPoints.size());

        assertEquals(Point2.pack(3, 7), BlockConfigCodec.encodeAs("packed", Integer.class,
                AgentApiJson.nodes().objectNode().put("x", 3).put("y", 7)));
        assertEquals(Boolean.TRUE, BlockConfigCodec.encodeAs("flag", Boolean.class,
                AgentApiJson.nodes().booleanNode(true)));
        assertEquals("hello", BlockConfigCodec.encodeAs("msg", String.class,
                AgentApiJson.nodes().textNode("hello")));
        assertEquals(1.5f, BlockConfigCodec.encodeAs("num", Float.class,
                AgentApiJson.nodes().numberNode(1.5f)));
        assertNull(BlockConfigCodec.decode(null));
        Map<?, ?> bytesDecoded = (Map<?, ?>) BlockConfigCodec.decode(new byte[] { 1, 2, 3, 4 });
        assertEquals("bytes", bytesDecoded.get("type"));
        assertEquals(4, bytesDecoded.get("length"));
        assertThrows(AgentApiException.class, () -> BlockConfigCodec.encodeAs("bad", Point2.class,
                AgentApiJson.nodes().textNode("oops")));
    }
}
