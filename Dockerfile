# Kindesk internet server (relay). Lets devices on different networks join one meeting.
# It only passes along data that is already locked with the room code; it never sees the code.
FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY KindeskRelay.java KindeskAdmin.java KindeskPro.java KindeskAccounts.java Account.java Planner.java RelayLink.java WebSocket.java Room.java SecureChannel.java ./
RUN mkdir out && javac -d out *.java

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /src/out /app/classes
COPY web.html web-delete.html download.html PRIVACY_POLICY.md icon-192.png icon-512.png /app/
ENV PORT=8080
EXPOSE 8080
CMD ["java", "-Xmx256m", "-cp", "/app/classes", "app.kindesk.KindeskRelay"]
