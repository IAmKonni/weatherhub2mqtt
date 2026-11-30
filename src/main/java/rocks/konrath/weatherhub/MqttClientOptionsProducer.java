package rocks.konrath.weatherhub;

import java.nio.charset.StandardCharsets;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

import io.smallrye.common.annotation.Identifier;
import io.smallrye.reactive.messaging.mqtt.session.MqttClientSessionOptions;
import io.vertx.core.buffer.Buffer;

/**
 * Options of the MQTT connection shared by all channels ({@code client-options-name=weatherhub2mqtt}).
 * <p>
 * The connector itself cannot configure the topic and payload of the last will, so the complete connection is
 * built here from {@link MqttConfig}: if the application loses the connection, the broker publishes
 * {@value Topics#OFFLINE} to the availability topic and Home Assistant shows all sensors as unavailable.
 */
@ApplicationScoped
public class MqttClientOptionsProducer {

	public static final String NAME = "weatherhub2mqtt";

	@Produces
	@Identifier(NAME)
	MqttClientSessionOptions options(MqttConfig config, Topics topics) {
		MqttClientSessionOptions options = new MqttClientSessionOptions()
				.setHostname(config.host())
				.setPort(config.port())
				.setClientId(config.clientId())
				.setSsl(config.ssl())
				.setTrustAll(config.trustAll())
				.setCleanSession(true)
				.setWillTopic(topics.availability())
				.setWillQoS(config.qos())
				.setWillRetain(true);
		options.setWillMessageBytes(Buffer.buffer(Topics.OFFLINE, StandardCharsets.UTF_8.name()));
		config.username().ifPresent(options::setUsername);
		config.password().ifPresent(options::setPassword);
		return options;
	}
}
