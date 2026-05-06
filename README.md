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