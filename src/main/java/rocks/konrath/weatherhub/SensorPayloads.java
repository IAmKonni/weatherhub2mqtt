package rocks.konrath.weatherhub;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Builds the MQTT payloads of a sensor: the state (current values as JSON object) and the Home Assistant
 * device discovery message.
 * <p>
 * The entities of a sensor depend on its type, not on its current values, so that the discovery message stays
 * the same while a value is temporarily missing. Missing values are {@code null} in the state; Home Assistant
 * then shows the entity as "unknown".
 */
public final class SensorPayloads {

	/** Sensor types (first byte of the id) that only measure the temperature. */
	static final Set<String> TEMPERATURE_ONLY_TYPES = Set.of("01", "02", "0A", "0F", "20");

	static final String ORIGIN_NAME = "weatherhub2mqtt";
	static final String ORIGIN_URL = "https://github.com/IAmKonni/weatherhub2mqtt";
	static final String MANUFACTURER = "Mobile Alerts";

	/** One Home Assistant entity of a sensor, read from the state JSON by {@code key}. */
	record Entity(String key, String platform, String name, String deviceClass, String unit, String stateClass,
			String entityCategory, boolean enabledByDefault) {

		static Entity measurement(String key, String name, String deviceClass, String unit) {
			return new Entity(key, "sensor", name, deviceClass, unit, "measurement", null, true);
		}
	}

	private SensorPayloads() {
	}

	/** Current values of a sensor; keys match {@link #entities(Sensor)}. */
	public static Map<String, Object> state(Sensor sensor, ZoneId zone) {
		Map<String, Object> state = new LinkedHashMap<>();
		state.put("label", label(sensor));
		switch (sensor) {
			case ThermalMultiSensor multi -> {
				state.put("temperature", multi.getTemperature());
				state.put("humidity", multi.getHumidity());
				state.put("temperature_1", multi.getTemperature2());
				state.put("humidity_1", multi.getHumidity2());
				state.put("temperature_2", multi.getTemperature3());
				state.put("humidity_2", multi.getHumidity3());
				state.put("temperature_3", multi.getTemperature4());
				state.put("humidity_3", multi.getHumidity4());
			}
			case ThermalSensor thermal -> {
				state.put("temperature", thermal.getTemperature());
				state.put("humidity", thermal.getHumidity());
			}
			case RainSensor rain -> {
				state.put("rain", rain.getRainfall());
				state.put("rain_total", rain.getRainTotal());
			}
			default -> {
				// no values
			}
		}
		state.put("battery_low", sensor.getLowBattery() == null ? null : sensor.getLowBattery() ? "ON" : "OFF");
		state.put("time", timestamp(sensor.getTime(), zone));
		state.put("last_seen", timestamp(sensor.getLastSeen(), zone));
		state.put("source", sensor.getSource());
		return state;
	}

	/** Entities of a sensor. */
	static List<Entity> entities(Sensor sensor) {
		List<Entity> entities = new ArrayList<>();
		switch (sensor) {
			case ThermalMultiSensor multi -> {
				entities.add(temperature("temperature", "Temperature"));
				entities.add(humidity("humidity", "Humidity"));
				for (int channel = 1; channel <= 3; channel++) {
					entities.add(temperature("temperature_" + channel, "Temperature " + channel));
					entities.add(humidity("humidity_" + channel, "Humidity " + channel));
				}
			}
			case ThermalSensor thermal -> {
				entities.add(temperature("temperature", "Temperature"));
				if (thermal.getHumidity() != null || !TEMPERATURE_ONLY_TYPES.contains(type(sensor))) {
					entities.add(humidity("humidity", "Humidity"));
				}
			}
			case RainSensor rain -> {
				entities.add(Entity.measurement("rain", "Rain", "precipitation", "mm"));
				entities.add(new Entity("rain_total", "sensor", "Rain total", "precipitation", "mm", "total_increasing",
						null, true));
			}
			default -> {
				// no values
			}
		}
		entities.add(new Entity("battery_low", "binary_sensor", "Battery", "battery", null, null, "diagnostic", true));
		entities.add(new Entity("time", "sensor", "Last measurement", "timestamp", null, null, "diagnostic", true));
		entities.add(new Entity("last_seen", "sensor", "Last seen", "timestamp", null, null, "diagnostic", false));
		return entities;
	}

	/**
	 * Home Assistant device discovery message
	 * (<a href="https://www.home-assistant.io/integrations/mqtt/#device-discovery-payload">device discovery</a>):
	 * one device per sensor with one entity per value, all reading the state topic of the sensor.
	 */
	public static Map<String, Object> discovery(Sensor sensor, Topics topics, String version, int qos) {
		String deviceId = Topics.deviceId(sensor.getId());

		Map<String, Object> device = new LinkedHashMap<>();
		device.put("ids", List.of(deviceId));
		String label = label(sensor);
		device.put("name", label == null ? sensor.getId() : label);
		device.put("mf", MANUFACTURER);
		device.put("mdl", model(sensor));
		device.put("sn", sensor.getId().toUpperCase(Locale.ROOT));

		Map<String, Object> origin = new LinkedHashMap<>();
		origin.put("name", ORIGIN_NAME);
		origin.put("sw", version);
		origin.put("url", ORIGIN_URL);

		Map<String, Object> components = new LinkedHashMap<>();
		for (Entity entity : entities(sensor)) {
			Map<String, Object> component = new LinkedHashMap<>();
			component.put("p", entity.platform());
			component.put("name", entity.name());
			component.put("unique_id", deviceId + "_" + entity.key());
			component.put("value_template", "{{ value_json." + entity.key() + " }}");
			putIfNotNull(component, "device_class", entity.deviceClass());
			putIfNotNull(component, "unit_of_measurement", entity.unit());
			putIfNotNull(component, "state_class", entity.stateClass());
			putIfNotNull(component, "entity_category", entity.entityCategory());
			if ("binary_sensor".equals(entity.platform())) {
				component.put("payload_on", "ON");
				component.put("payload_off", "OFF");
			}
			if (!entity.enabledByDefault()) {
				component.put("enabled_by_default", false);
			}
			components.put(deviceId + "_" + entity.key(), component);
		}

		Map<String, Object> discovery = new LinkedHashMap<>();
		discovery.put("dev", device);
		discovery.put("o", origin);
		discovery.put("cmps", components);
		discovery.put("state_topic", topics.state(sensor.getId()));
		discovery.put("availability_topic", topics.availability());
		discovery.put("payload_available", Topics.ONLINE);
		discovery.put("payload_not_available", Topics.OFFLINE);
		discovery.put("qos", qos);
		return discovery;
	}

	/** Model shown in Home Assistant, e.g. {@code "ID03 temperature/humidity sensor"}. */
	static String model(Sensor sensor) {
		String kind = switch (sensor) {
			case ThermalMultiSensor multi -> "temperature/humidity sensor with 3 channels";
			case ThermalSensor thermal -> entities(sensor).stream().anyMatch(e -> e.key().equals("humidity"))
					? "temperature/humidity sensor"
					: "temperature sensor";
			case RainSensor rain -> "rain sensor";
			default -> "sensor";
		};
		String type = type(sensor);
		return type.isEmpty() ? kind : "ID" + type + " " + kind;
	}

	/** Sensor type: first byte of the id, e.g. {@code "03"}; empty if unknown. */
	static String type(Sensor sensor) {
		String id = sensor.getId();
		return id == null || id.length() < 2 ? "" : id.substring(0, 2).toUpperCase(Locale.ROOT);
	}

	/** Label of the sensor as set in the Mobile Alerts app; {@code null} if blank. */
	static String label(Sensor sensor) {
		String label = sensor.getLabel();
		return label == null || label.isBlank() ? null : label.trim();
	}

	private static Entity temperature(String key, String name) {
		return Entity.measurement(key, name, "temperature", "°C");
	}

	private static Entity humidity(String key, String name) {
		return Entity.measurement(key, name, "humidity", "%");
	}

	private static String timestamp(LocalDateTime time, ZoneId zone) {
		return time == null ? null : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(time.atZone(zone));
	}

	private static void putIfNotNull(Map<String, Object> map, String key, Object value) {
		if (value != null) {
			map.put(key, value);
		}
	}
}
