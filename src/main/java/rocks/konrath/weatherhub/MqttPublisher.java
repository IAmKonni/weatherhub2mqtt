package rocks.konrath.weatherhub;

import java.time.Duration;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.eclipse.microprofile.reactive.messaging.OnOverflow;
import org.jboss.logging.Logger;

import io.micrometer.core.instrument.MeterRegistry;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.smallrye.mutiny.Uni;
import io.smallrye.reactive.messaging.MutinyEmitter;
import io.smallrye.reactive.messaging.mqtt.SendingMqttMessageMetadata;

/**
 * Publishes messages to the MQTT broker (channel {@code mqtt}).
 * <p>
 * Publishing does not block: while the broker is unreachable, messages are buffered and sent after the
 * reconnect; if the buffer is full, messages are dropped (the next poll publishes current values again).
 * <p>
 * Metrics: {@code weatherhub_mqtt_messages_total{type,result=sent|failed}}.
 */
@ApplicationScoped
public class MqttPublisher {

	private static final Logger LOG = Logger.getLogger(MqttPublisher.class);

	public static final String CHANNEL = "mqtt";

	static final String TYPE_AVAILABILITY = "availability";
	static final String TYPE_DISCOVERY = "discovery";
	static final String TYPE_STATE = "state";

	@Inject
	@Channel(CHANNEL)
	@OnOverflow(value = OnOverflow.Strategy.BUFFER, bufferSize = 1024)
	MutinyEmitter<String> emitter;

	@Inject
	MqttConfig config;

	@Inject
	MeterRegistry registry;

	/** Publishes without waiting for the broker; failures are logged. */
	public void publish(String type, String topic, String payload, boolean retain) {
		try {
			send(type, topic, payload, retain).subscribe().with(ignored -> {
			}, failure -> failed(type, topic, failure));
		} catch (RuntimeException e) {
			failed(type, topic, e);
		}
	}

	/** Publishes and waits up to {@code timeout} for the broker to acknowledge the message. */
	public boolean publishAndWait(String type, String topic, String payload, boolean retain, Duration timeout) {
		try {
			send(type, topic, payload, retain).await().atMost(timeout);
			return true;
		} catch (RuntimeException e) {
			failed(type, topic, e);
			return false;
		}
	}

	private Uni<Void> send(String type, String topic, String payload, boolean retain) {
		Message<String> message = Message.of(payload)
				.addMetadata(new SendingMqttMessageMetadata(topic, MqttQoS.valueOf(config.qos()), retain));
		LOG.debugf("Publishing %s to %s: %s", type, topic, payload);
		return emitter.sendMessage(message).onItem().invoke(() -> count(type, "sent"));
	}

	private void failed(String type, String topic, Throwable e) {
		LOG.warnf("Could not publish %s to %s: %s", type, topic, e.toString());
		count(type, "failed");
	}

	private void count(String type, String result) {
		registry.counter("weatherhub.mqtt.messages", "type", type, "result", result).increment();
	}
}
