package rocks.konrath.weatherhub;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.inject.Inject;

import org.eclipse.microprofile.reactive.messaging.Message;
import org.eclipse.microprofile.reactive.messaging.spi.Connector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.reactive.messaging.memory.TestOutgoing;
import io.smallrye.reactive.messaging.memory.TestingConnector;
import io.smallrye.reactive.messaging.mqtt.SendingMqttMessageMetadata;

/** Polls the sensors of the test portal page and checks the published MQTT messages (in-memory connector). */
@QuarkusTest
class SensorPollerTest {

	@Inject
	SensorPoller poller;

	@Inject
	@Connector(TestingConnector.CONNECTOR)
	TestingConnector connector;

	@Inject
	ObjectMapper objectMapper;

	private SensorServiceTest.FakeClient client;
	private TestOutgoing<String> sink;

	/** A published message. */
	record Published(String topic, String payload, boolean retain) {
	}

	@BeforeEach
	void setUp() {
		client = new SensorServiceTest.FakeClient();
		QuarkusMock.installMockForType(client, WeatherhubClient.class);
		poller.forgetPublishedDiscovery();
		sink = connector.sink(MqttPublisher.CHANNEL);
		sink.clear();
	}

	private List<Published> published() {
		return sink.sent().stream().map(SensorPollerTest::toPublished).toList();
	}

	private static Published toPublished(Message<String> message) {
		SendingMqttMessageMetadata metadata = message.getMetadata(SendingMqttMessageMetadata.class).orElseThrow();
		return new Published(metadata.getTopic(), message.getPayload(), metadata.isRetain());
	}

	/** The incoming channel is processed asynchronously. */
	private void awaitPublished(int count) {
		long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
		while (sink.sent().size() < count && System.nanoTime() < deadline) {
			Thread.onSpinWait();
		}
	}

	private Map<String, Published> byTopic(List<Published> messages) {
		return messages.stream().collect(Collectors.toMap(Published::topic, m -> m, (a, b) -> b));
	}

	@Test
	void publishesAvailabilityDiscoveryAndStates() {
		assertTrue(poller.poll());

		Map<String, Published> messages = byTopic(published());
		assertEquals(new Published("weatherhub2mqtt/status", "online", true), messages.get("weatherhub2mqtt/status"));

		Published discovery = messages.get("homeassistant/device/weatherhub_0305e29cc32e/config");
		assertTrue(discovery.retain());
		JsonNode config = objectMapper.readTree(discovery.payload());
		assertEquals("Außen", config.get("dev").get("name").asString());
		assertEquals("weatherhub2mqtt/0305E29CC32E", config.get("state_topic").asString());
		assertEquals("temperature",
				config.get("cmps").get("weatherhub_0305e29cc32e_temperature").get("device_class").asString());

		Published state = messages.get("weatherhub2mqtt/0305E29CC32E");
		assertTrue(state.retain());
		JsonNode values = objectMapper.readTree(state.payload());
		assertEquals(-6.5, values.get("temperature").asDouble(), 0.001);
		assertEquals(87, values.get("humidity").asInt());
		assertEquals("2022-09-23T09:24:26+02:00", values.get("time").asString());

		assertTrue(messages.containsKey("homeassistant/device/weatherhub_115cce323fad/config"));
		assertTrue(messages.containsKey("weatherhub2mqtt/085148DB8CA0"));
		assertEquals(4, published().stream().filter(m -> m.topic().endsWith("/config")).count());
		assertEquals(4L, poller.sensorCount());
	}

	@Test
	void publishesUnchangedDiscoveryOnlyOnce() {
		poller.poll();
		sink.clear();

		poller.poll();

		assertFalse(published().stream().anyMatch(m -> m.topic().endsWith("/config")));
		assertEquals(5, published().size()); // availability + 4 states
	}

	@Test
	void republishesDiscoveryWhenHomeAssistantComesOnline() throws InterruptedException {
		poller.poll();
		sink.clear();

		connector.<String> source(SensorPoller.HOME_ASSISTANT_STATUS_CHANNEL).deliver("online");
		awaitPublished(9);

		assertEquals(4, published().stream().filter(m -> m.topic().endsWith("/config")).count());
		assertEquals(4, published().stream().filter(m -> m.topic().matches("weatherhub2mqtt/[0-9A-F]{12}")).count());

		sink.clear();
		connector.<String> source(SensorPoller.HOME_ASSISTANT_STATUS_CHANNEL).deliver("offline");
		connector.<String> source(SensorPoller.HOME_ASSISTANT_STATUS_CHANNEL).deliver("online");
		awaitPublished(9);
		Thread.sleep(200);
		assertEquals(9, published().size()); // only for "online"
	}

	@Test
	void publishesNothingIfThePortalFails() {
		client.failure = new WeatherhubException("down");

		assertFalse(poller.poll());

		assertTrue(published().isEmpty());
		assertEquals("down", poller.lastError());
	}
}
