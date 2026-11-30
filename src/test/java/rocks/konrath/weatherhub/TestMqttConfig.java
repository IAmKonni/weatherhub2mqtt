package rocks.konrath.weatherhub;

import java.util.Optional;

/** {@link MqttConfig} with the defaults, for tests without CDI. */
record TestMqttConfig(String baseTopic, String discoveryPrefix) implements MqttConfig {

	TestMqttConfig() {
		this("weatherhub2mqtt", "homeassistant");
	}

	@Override
	public String host() {
		return "localhost";
	}

	@Override
	public int port() {
		return 1883;
	}

	@Override
	public Optional<String> username() {
		return Optional.empty();
	}

	@Override
	public Optional<String> password() {
		return Optional.empty();
	}

	@Override
	public String clientId() {
		return "weatherhub2mqtt";
	}

	@Override
	public boolean ssl() {
		return false;
	}

	@Override
	public boolean trustAll() {
		return false;
	}

	@Override
	public int qos() {
		return 1;
	}

	@Override
	public boolean retain() {
		return true;
	}

	@Override
	public Discovery discovery() {
		return new Discovery() {
			@Override
			public boolean enabled() {
				return true;
			}

			@Override
			public String prefix() {
				return discoveryPrefix;
			}
		};
	}
}
