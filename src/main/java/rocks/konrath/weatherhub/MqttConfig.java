package rocks.konrath.weatherhub;

import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Connection to the MQTT broker and topic layout ({@code MQTT_*} environment variables).
 */
@ConfigMapping(prefix = "mqtt")
public interface MqttConfig {

	/** Host name of the broker. */
	@WithDefault("localhost")
	String host();

	/** Port of the broker. */
	@WithDefault("1883")
	int port();

	Optional<String> username();

	Optional<String> password();

	/** Client id; must be unique per broker. */
	@WithDefault("weatherhub2mqtt")
	String clientId();

	/** Use TLS for the connection to the broker. */
	@WithDefault("false")
	boolean ssl();

	/** Accept any server certificate (e.g. self-signed); only relevant with {@link #ssl()}. */
	@WithDefault("false")
	boolean trustAll();

	/** Prefix of the state and availability topics. */
	@WithDefault("weatherhub2mqtt")
	String baseTopic();

	/** QoS of all published messages (0, 1 or 2). */
	@WithDefault("1")
	int qos();

	/** Publish the sensor states as retained messages. */
	@WithDefault("true")
	boolean retain();

	Discovery discovery();

	/** Home Assistant MQTT discovery. */
	interface Discovery {

		/** Publish discovery messages for Home Assistant. */
		@WithDefault("true")
		boolean enabled();

		/** Discovery prefix configured in Home Assistant. */
		@WithDefault("homeassistant")
		String prefix();
	}
}
