package rocks.konrath.weatherhub;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class SensorPayloadsTest {

	private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

	private final Topics topics = new Topics(new TestMqttConfig());

	private static ThermalSensor thermal(String id, Float temperature, Integer humidity) {
		ThermalSensor sensor = new ThermalSensor();
		sensor.setId(id);
		sensor.setLabel("Außen");
		sensor.setTime(LocalDateTime.of(2022, 9, 23, 9, 24, 0));
		sensor.setTemperature(temperature);
		sensor.setHumidity(humidity);
		return sensor;
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Map<String, Object>> components(Map<String, Object> discovery) {
		return (Map<String, Map<String, Object>>) discovery.get("cmps");
	}

	@Test
	void topics() {
		assertEquals("weatherhub2mqtt/status", topics.availability());
		assertEquals("weatherhub2mqtt/0305E29CC32E", topics.state("0305e29cc32e"));
		assertEquals("homeassistant/device/weatherhub_0305e29cc32e/config", topics.discovery("0305E29CC32E"));
		assertEquals("homeassistant/status", topics.homeAssistantStatus());

		Topics custom = new Topics(new TestMqttConfig("/home/weather/", "ha/"));
		assertEquals("home/weather/status", custom.availability());
		assertEquals("ha/device/weatherhub_0305e29cc32e/config", custom.discovery("0305E29CC32E"));
	}

	@Test
	void stateOfThermalSensor() {
		ThermalSensor sensor = thermal("0305E29CC32E", 6.5f, 87);
		sensor.setLowBattery(true);
		sensor.setLastSeen(LocalDateTime.of(2022, 9, 23, 9, 24, 29));
		sensor.setSource(Sensor.SOURCE_API);

		Map<String, Object> state = SensorPayloads.state(sensor, BERLIN);

		assertEquals("Außen", state.get("label"));
		assertEquals(List.of("label", "temperature", "humidity", "battery_low", "time", "last_seen", "source"),
				List.copyOf(state.keySet()));
		assertEquals(6.5f, state.get("temperature"));
		assertEquals(87, state.get("humidity"));
		assertEquals("ON", state.get("battery_low"));
		assertEquals("2022-09-23T09:24:00+02:00", state.get("time"));
		assertEquals("2022-09-23T09:24:29+02:00", state.get("last_seen"));
		assertEquals("api", state.get("source"));
	}

	@Test
	void unknownValuesAreNull() {
		Map<String, Object> state = SensorPayloads.state(thermal("0305E29CC32E", null, null), BERLIN);

		assertTrue(state.containsKey("temperature"));
		assertNull(state.get("temperature"));
		assertNull(state.get("humidity"));
		assertNull(state.get("battery_low"));
		assertNull(state.get("last_seen"));
		assertEquals("portal", state.get("source"));
	}

	@Test
	void discoveryOfThermalSensor() {
		Map<String, Object> discovery = SensorPayloads.discovery(thermal("0305E29CC32E", 6.5f, 87), topics, "1.0.0", 1);

		@SuppressWarnings("unchecked")
		Map<String, Object> device = (Map<String, Object>) discovery.get("dev");
		assertEquals(List.of("weatherhub_0305e29cc32e"), device.get("ids"));
		assertEquals("Außen", device.get("name"));
		assertEquals("Mobile Alerts", device.get("mf"));
		assertEquals("ID03 temperature/humidity sensor", device.get("mdl"));
		assertEquals("weatherhub2mqtt/0305E29CC32E", discovery.get("state_topic"));
		assertEquals("weatherhub2mqtt/status", discovery.get("availability_topic"));

		Map<String, Map<String, Object>> components = components(discovery);
		assertEquals(List.of("weatherhub_0305e29cc32e_temperature", "weatherhub_0305e29cc32e_humidity",
				"weatherhub_0305e29cc32e_battery_low", "weatherhub_0305e29cc32e_time",
				"weatherhub_0305e29cc32e_last_seen"), List.copyOf(components.keySet()));

		Map<String, Object> temperature = components.get("weatherhub_0305e29cc32e_temperature");
		assertEquals("sensor", temperature.get("p"));
		assertEquals("temperature", temperature.get("device_class"));
		assertEquals("°C", temperature.get("unit_of_measurement"));
		assertEquals("measurement", temperature.get("state_class"));
		assertEquals("{{ value_json.temperature }}", temperature.get("value_template"));
		assertEquals("weatherhub_0305e29cc32e_temperature", temperature.get("unique_id"));

		Map<String, Object> battery = components.get("weatherhub_0305e29cc32e_battery_low");
		assertEquals("binary_sensor", battery.get("p"));
		assertEquals("battery", battery.get("device_class"));
		assertEquals("diagnostic", battery.get("entity_category"));
		assertEquals("ON", battery.get("payload_on"));

		assertEquals(false, components.get("weatherhub_0305e29cc32e_last_seen").get("enabled_by_default"));
	}

	@Test
	void temperatureOnlySensorHasNoHumidity() {
		Map<String, Object> discovery = SensorPayloads.discovery(thermal("0201ABCDEF12", 6.5f, null), topics, "1", 1);
		assertFalse(components(discovery).containsKey("weatherhub_0201abcdef12_humidity"));
		assertEquals("ID02 temperature sensor", ((Map<?, ?>) discovery.get("dev")).get("mdl"));
	}

	@Test
	void humiditySensorKeepsHumidityWithoutValue() {
		Map<String, Object> discovery = SensorPayloads.discovery(thermal("0305E29CC32E", 6.5f, null), topics, "1", 1);
		assertTrue(components(discovery).containsKey("weatherhub_0305e29cc32e_humidity"));
	}

	@Test
	void multiSensorHasThreeChannels() {
		ThermalMultiSensor sensor = new ThermalMultiSensor();
		sensor.setId("115CCE323FAD");
		sensor.setLabel("Wohnen");
		sensor.setChannel(1, 22.8f, 60);
		sensor.setChannel(2, 23.1f, 46);
		sensor.setChannel(4, 21.7f, 49);

		Map<String, Object> state = SensorPayloads.state(sensor, BERLIN);
		assertEquals(22.8f, state.get("temperature"));
		assertEquals(23.1f, state.get("temperature_1"));
		assertEquals(46, state.get("humidity_1"));
		assertNull(state.get("temperature_2"));
		assertEquals(21.7f, state.get("temperature_3"));
		assertNull(state.get("time"));

		Map<String, Map<String, Object>> components = components(SensorPayloads.discovery(sensor, topics, "1", 1));
		assertEquals("Temperature 3", components.get("weatherhub_115cce323fad_temperature_3").get("name"));
		assertEquals("{{ value_json.humidity_2 }}",
				components.get("weatherhub_115cce323fad_humidity_2").get("value_template"));
		assertEquals(11, components.size());
	}

	@Test
	void rainSensor() {
		RainSensor sensor = new RainSensor();
		sensor.setId("085148DB8CA0");
		sensor.setLabel("Regen");
		sensor.setRainfall(0.5f);
		sensor.setRainTotal(28.1f);

		Map<String, Object> state = SensorPayloads.state(sensor, BERLIN);
		assertEquals(0.5f, state.get("rain"));
		assertEquals(28.1f, state.get("rain_total"));

		Map<String, Map<String, Object>> components = components(SensorPayloads.discovery(sensor, topics, "1", 1));
		assertEquals("precipitation", components.get("weatherhub_085148db8ca0_rain").get("device_class"));
		assertEquals("total_increasing", components.get("weatherhub_085148db8ca0_rain_total").get("state_class"));
	}

	@Test
	void blankLabelIsNullInState() {
		ThermalSensor sensor = thermal("0305E29CC32E", 1f, 1);
		sensor.setLabel(" ");
		Map<String, Object> state = SensorPayloads.state(sensor, BERLIN);
		assertTrue(state.containsKey("label"));
		assertNull(state.get("label"));

		sensor.setLabel(null);
		assertNull(SensorPayloads.state(sensor, BERLIN).get("label"));
	}

	@Test
	void deviceNameFallsBackToId() {
		ThermalSensor sensor = thermal("0305E29CC32E", 1f, 1);
		sensor.setLabel(" ");
		assertEquals("0305E29CC32E", ((Map<?, ?>) SensorPayloads.discovery(sensor, topics, "1", 1).get("dev")).get("name"));
	}
}
