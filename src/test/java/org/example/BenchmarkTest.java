package org.example;

import static java.util.Objects.nonNull;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisStringCommands;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.example.dao.CityDAO;
import org.example.dao.CountryDAO;
import org.example.domain.City;
import org.example.domain.Country;
import org.example.domain.CountryLanguage;
import org.example.redis.CityCountry;
import org.example.redis.Language;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.hibernate.cfg.Environment;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.Options;
import org.openjdk.jmh.runner.options.OptionsBuilder;

@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 2, time = 5)
@Measurement(iterations = 3, time = 5)
@Fork(1)
public class BenchmarkTest {
	private SessionFactory sessionFactory;
	private RedisClient redisClient;
	private ObjectMapper mapper;
	private CityDAO cityDAO;
	private CountryDAO countryDAO;
	List<Integer> ids = List.of(3, 2545, 123, 4, 189, 89, 3458, 1189, 10, 102);

	public static void main(String[] args) {
		Options options = new OptionsBuilder()
				.include(BenchmarkTest.class.getSimpleName())
				.build();
		try {
			new Runner(options).run();
		} catch (RunnerException e) {
			throw new RuntimeException(e);
		}
	}

	@Setup(Level.Trial)
	public void setup() {
		sessionFactory = prepareRelationalDb();
		redisClient = prepareRedisClient();
		mapper = new ObjectMapper();
		cityDAO = new CityDAO(sessionFactory);
		countryDAO = new CountryDAO(sessionFactory);

		try (Session session = sessionFactory.getCurrentSession()) {
			session.beginTransaction();
			List<Country> countries = countryDAO.getAll();
			List<City> allCities = cityDAO.getItems(0, cityDAO.getTotalCount());
			session.getTransaction().commit();


			List<CityCountry> cityCountries = allCities.stream().map(city -> {
				CityCountry res = new CityCountry();
				res.setId(city.getId());
				res.setName(city.getName());
				res.setPopulation(city.getPopulation());
				res.setDistrict(city.getDistrict());

				Country country = city.getCountry();
				res.setAlternativeCountryCode(country.getAlternativeCode());
				res.setContinent(country.getContinent());
				res.setCountryCode(country.getCode());
				res.setCountryName(country.getName());
				res.setCountryPopulation(country.getPopulation());
				res.setCountryRegion(country.getRegion());
				res.setCountrySurfaceArea(country.getSurfaceArea());
				Set<CountryLanguage> countryLanguages = country.getLanguages();
				Set<Language> languages = countryLanguages.stream().map(cl -> {
					Language language = new Language();
					language.setLanguage(cl.getLanguage());
					language.setIsOfficial(cl.getIsOfficial());
					language.setPercentage(cl.getPercentage());
					return language;
				}).collect(Collectors.toSet());
				res.setLanguages(languages);

				return res;
			}).toList();

			try (StatefulRedisConnection<String, String> connection = redisClient.connect()) {
				RedisStringCommands<String, String> sync = connection.sync();
				for (CityCountry cityCountry : cityCountries) {
					try {
						sync.set(String.valueOf(cityCountry.getId()),
								mapper.writeValueAsString(cityCountry));
					} catch (JsonProcessingException e) {
						throw new RuntimeException(e);
					}
				}
			}
		}
	}

	@TearDown(Level.Trial)
	public void tearDown() {
		if (nonNull(sessionFactory)) {
			sessionFactory.close();
		}
		if (nonNull(redisClient)) {
			redisClient.shutdown();
		}
	}

	@Benchmark
	public void readFromRedis() {
		try (StatefulRedisConnection<String, String> connection = redisClient.connect()) {
			RedisStringCommands<String, String> sync = connection.sync();
			for (Integer id : ids) {
				String value = sync.get(String.valueOf(id));
				try {
					mapper.readValue(value, CityCountry.class);
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
			}
		}
	}

	@Benchmark
	public void readFromMySQL() {
		try (Session session = sessionFactory.getCurrentSession()) {
			session.beginTransaction();
			for (Integer id : ids) {
				City city = cityDAO.getById(id);
				//чтоб наверняка получить полный объект (без прокси-заглушек), явно запросим у страны список языков
				Set<CountryLanguage> languages = city.getCountry().getLanguages();
			}
			session.getTransaction().commit();
		}
	}

	private static SessionFactory prepareRelationalDb() {
		final SessionFactory sessionFactory;
		Properties properties = new Properties();
		properties.put(Environment.DIALECT, "org.hibernate.dialect.MySQL8Dialect");
		properties.put(Environment.DRIVER, "com.p6spy.engine.spy.P6SpyDriver");
		properties.put(Environment.URL, "jdbc:p6spy:mysql://localhost:3306/world");

		Properties secretProperties = new Properties();
		try (InputStream inputStream = new FileInputStream("application.properties")) {
			secretProperties.load(inputStream);
		} catch (IOException e) {
			throw new RuntimeException("Не удалось загрузить application.properties" + e);
		}

		String dbUser = secretProperties.getProperty("db.user");
		String dbPass = secretProperties.getProperty("db.password");

		if (dbUser == null || dbPass == null) {
			throw new RuntimeException("В application.properties не найден user или password");
		}
		properties.put(Environment.USER, dbUser);
		properties.put(Environment.PASS, dbPass);
		properties.put(Environment.CURRENT_SESSION_CONTEXT_CLASS, "thread");
		properties.put(Environment.HBM2DDL_AUTO, "validate");
		properties.put(Environment.STATEMENT_BATCH_SIZE, "100");

		sessionFactory = new Configuration()
				.addAnnotatedClass(City.class)
				.addAnnotatedClass(Country.class)
				.addAnnotatedClass(CountryLanguage.class)
				.addProperties(properties)
				.buildSessionFactory();

		return sessionFactory;
	}

	private static RedisClient prepareRedisClient() {
		RedisClient redisClient = RedisClient.create(RedisURI.create("localhost", 6379));
		try (StatefulRedisConnection<String, String> connection = redisClient.connect()) {
			//log.info("Connected to Redis");
			System.out.println("Connected to Redis for benchmark");
		}
		return redisClient;
	}
}