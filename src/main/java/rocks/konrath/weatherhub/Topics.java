package rocks.konrath.weatherhub;

import java.util.Locale;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * MQTT topics:
 * <ul>
 * <li>{@code <base>/status}: {@value #ONLINE} / {@value #OFFLINE} (retained, last will)</li>
 * <li>{@code <base>/<sensor id>}: current values of a sensor as JSON</li>
 * <li>{@code <discovery prefix>/device/weatherhub_<sensor id>/config}: Home Assistant device discovery</li>
 * </ul>
 */
@ApplicationScoped
public class Topics {

	public static final String ONLINE = "online";
	public static final String OFFLINE = "offline";

	@Inject
	MqttConfig config;

	public Topics() {
	}

	Topics(MqttConfig config) {
		this.config = config;
	}

	public String availability() {
		return base() + "/status";
	}

	public String state(String sensorId) {
		return base() + "/" + normalize(sensorId);
	}

	public String discovery(String sensorId) {
		return trimSlashes(config.discovery().prefix()) + "/device/" + deviceId(sensorId) + "/config";
	}

	/** Birth / last will topic of Home Assistant. */
	public String homeAssistantStatus() {
		return trimSlashes(config.discovery().prefix()) + "/status";
	}

	/** Id of the Home Assistant device of a sensor; also the prefix of the entities' unique ids. */
	public static String deviceId(String sensorId) {
		return "weatherhub_" + normalize(sensorId).toLowerCase(Locale.ROOT);
	}

	private String base() {
		return trimSlashes(config.baseTopic());
	}

	private static String normalize(String sensorId) {
		return sensorId.toUpperCase(Locale.ROOT);
	}

	private static String trimSlashes(String topic) {
		return topic.replaceAll("^/+|/+$", "");
	}
}
