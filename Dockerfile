# Usamos una versión de Java compatible con tu código
FROM eclipse-temurin:21-jdk

# Carpeta de trabajo dentro del servidor virtual
WORKDIR /app

# Copiamos todo tu proyecto al servidor
COPY . .

# Compilamos el Servidor
# Nota: Usamos ":" porque Railway es Linux. Compilamos todo el paquete servidor.
RUN javac -d bin -cp "lib/*" src/servidor/*.java

# Comando para arrancar el servidor
CMD ["java", "-cp", "bin:lib/*", "servidor.ServidorChat"]