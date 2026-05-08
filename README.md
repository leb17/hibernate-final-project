1. Task – a project on the topic of SQL, JDBC and Hibernate. There is a MySQL relational database with the following schema (country-city, language by country). There is a frequently executed query for cities, which is causing performance issues.
2. Proposed solution – move all frequently requested data to Redis (key-value in-memory storage). The result is a comparison of the speeds at which the same data is retrieved from MySQL and Redis.
3. Stack:
   - Java 21
   - Maven
   - Hibernate
   - MySQL
   - Redis
   - P6Spy
   - Docker
4. Domain:
   - City
   - Country
   - Country language

DAO – methods for retrieving data from MySQL.
Redis DTO – CityCountry class.

5. Setup – Before running the application, restore the database from the attached dump file `dump-hibernate-final.sql`.
Create an `application.properties` file in the project root directory and specify the database username and password using the `db.user` and `db.password` fields.

--------------

1. Задача - проект по теме: SQL, JDBC и Hibernate. Есть реляционная БД MySQL со схемой (страна-город, язык по стране). Есть частый запрос города, который тормозит. 
2. Реализуемое решение – вынести все данные, которые запрашиваются часто, в Redis (in memory storage типа ключ-значение). В итоге сравниваются скорости получения одних и тех же данных из MySQL и Redis.
3. Технологический стэк:
   - Java 21
   - Maven
   - Hibernate
   - MySQL
   - Redis
   - P6Spy
   - Docker
4. Domain:
   - City
   - Country
   - Country language
   
DAO - методы получения данных из MySQL.
Redis DTO - класс CityCountry.

5. Запуск - перед запуском приложения развернуть БД из приложенного дампа dump-hibernate-final.sql. 
Создать файл application.properties в корне проекта и указать логин и пароль к БД, используя поля db.user и db.password.