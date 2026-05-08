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
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.example.dao.CountryDAO;
import org.example.dao.CityDAO;
import org.example.domain.City;
import org.example.domain.Country;
import org.example.domain.CountryLanguage;
import org.example.redis.CityCountry;
import org.example.redis.Language;
import org.flywaydb.core.Flyway;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.hibernate.cfg.Environment;

@Slf4j
public class Main {
	private final SessionFactory sessionFactory;
	private final RedisClient redisClient;

	private final ObjectMapper mapper;

	private final CityDAO cityDAO;
	private final CountryDAO countryDAO;

	public Main() {
		sessionFactory = prepareRelationalDb();
		cityDAO = new CityDAO(sessionFactory);
		countryDAO = new CountryDAO(sessionFactory);

		redisClient = prepareRedisClient();
		mapper = new ObjectMapper();
	}

	/**
	 * docker run -d --name redis-stack -p 6379:6379 -p 8001:8001 redis/redis-stack:latest
	 * @return RedisClient
	 */
	private RedisClient prepareRedisClient() {
		RedisClient redisClient = RedisClient.create(RedisURI.create("localhost", 6379));
		try (StatefulRedisConnection<String, String> connection = redisClient.connect()) {
			log.info("Connected to Redis");
		}
		return redisClient;
	}

	private SessionFactory prepareRelationalDb() {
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

	private void shutdown() {
		if (nonNull(sessionFactory)) {
			sessionFactory.close();
		}
		if (nonNull(redisClient)) {
			redisClient.shutdown();
		}
	}

	private List<City> fetchData(Main main) {
		try (Session session = main.sessionFactory.getCurrentSession()) {
			List<City> allCities = new ArrayList<>();
			session.beginTransaction();

			List<Country> countries = main.countryDAO.getAll();
			int totalCount = main.cityDAO.getTotalCount();
			int step = 500;
			for (int i = 0; i < totalCount; i += step) {
				allCities.addAll(main.cityDAO.getItems(i, step));
			}
			session.getTransaction().commit();
			return allCities;
		}
	}

	private List<CityCountry> transformData(List<City> cities) {
		return cities.stream().map(city -> {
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
		}).collect(Collectors.toList());
	}

	private void pushToRedis(List<CityCountry> data) {
		try (StatefulRedisConnection<String, String> connection = redisClient.connect()) {
			RedisStringCommands<String, String> sync = connection.sync();
			for (CityCountry cityCountry : data) {
				try {
					sync.set(String.valueOf(cityCountry.getId()), mapper.writeValueAsString(cityCountry));
				} catch (JsonProcessingException e) {
					log.error("Ошибка записи в redis {}", String.valueOf(e));
				}
			}
		}
	}

	private void testRedisData(List<Integer> ids) {
		try (StatefulRedisConnection<String, String> connection = redisClient.connect()) {
			log.info("В тесте установлено соединение с Redis");
			RedisStringCommands<String, String> sync = connection.sync();
			for (Integer id : ids) {
				String value = sync.get(String.valueOf(id));
				try {
					mapper.readValue(value, CityCountry.class);
				} catch (JsonProcessingException e) {
					log.error("Ошибка чтения из redis {}", String.valueOf(e));
				}
			}
		}
	}

	private void testMysqlData(List<Integer> ids) {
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

	private static void runMigrations() {
		Properties secretProperties = new Properties();
		try (InputStream inputStream = new FileInputStream("application.properties")) {
			secretProperties.load(inputStream);
		} catch (IOException e) {
			throw new RuntimeException("Не удалось загрузить application.properties" + e);
		}
		String dbUser = secretProperties.getProperty("db.user");
		String dbPass = secretProperties.getProperty("db.password");

		Flyway flyway = Flyway.configure()
				.dataSource("jdbc:mysql://localhost:3306/world", dbUser, dbPass)
				.baselineOnMigrate(true)
				.baselineVersion("0")
				.load();
		flyway.migrate();
	}

	public static void main(String[] args) {
		runMigrations();

		Main main = new Main();
		List<City> allCities = main.fetchData(main);
		log.info("Загружено городов: {}", allCities.size());
		List<CityCountry> preparedData = main.transformData(allCities);
		main.pushToRedis(preparedData);

		main.sessionFactory.getCurrentSession().close();

		List<Integer> ids = List.of(3, 2545, 123, 4, 189, 89, 3458, 1189, 10, 102);

		//redis
		long startRedis = System.currentTimeMillis();
		main.testRedisData(ids);
		long stopRedis = System.currentTimeMillis();

		//mysql
		long startMysql = System.currentTimeMillis();
		main.testMysqlData(ids);
		long stopMysql = System.currentTimeMillis();

		System.out.printf("%s:\t%d ms\n", "Redis", (stopRedis - startRedis));
		System.out.printf("%s:\t%d ms\n", "MySQL", (stopMysql - startMysql));

		main.shutdown();
	}
}