@echo off
title CAMPUSYNC Server
echo Starting CAMPUSYNC... Please wait until you see "Started EquipmentRoomReservationApplication".
java -jar target\equipment-room-reservation-0.0.1-SNAPSHOT.jar --spring.datasource.password=nyaknyaknyak
pause