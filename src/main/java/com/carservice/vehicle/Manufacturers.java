package com.carservice.vehicle;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The brands behind the first three characters of a VIN, for cars and vans that turn up in Romania. A list of our own,
 * so that no VIN goes to anyone else. Codes that several brands share are left out: no brand is better than a wrong one.
 */
final class Manufacturers {

    private static final String CODES = """
            Alfa Romeo: ZAR ZAS
            Audi: WAU WA1 WUA WU1 TRU
            BMW: WBA WBS WBX WBY WB5 4US 5UM 5UX 5YM 3MW
            Chevrolet: KL1 1G1
            Citroën: VF7 VR7 VS7
            DAF: XLR
            Dacia: UU1
            Daewoo: UU6
            DS: VR1
            Ferrari: ZFF
            Fiat: ZFA ZFB ZFC
            Ford: WF0 NM0 SFA UN1 VS6 1FA 1FM 1FT 2FA 2FM 3FA MAJ
            Honda: JHL JHM SHH SHS NLA 1HG 2HG 2HK
            Hyundai: KMF KMH KM8 TMA TMC NLH NLJ MAL
            Iveco: ZCF
            Jaguar: SAD SAJ
            Jeep: ZAC 1J4 1J8
            Kia: KNA KNC KND KNE U5Y U6Y
            Lada: XTA
            Lancia: ZLA
            Land Rover: SAL
            Lexus: JTH JTJ JT8
            MAN: WMA
            Maserati: ZAM ZN6
            Mazda: JMZ JM1 JM3
            Mercedes-Benz: WDB WDC WDD WDF WMX W1K W1N W1T W1V VSA NMB 4JG 55S
            MG: SDP
            MINI: WMW WMZ
            Mitsubishi: JMB JMA JMY XMC XMD MMA MMB MMC
            Nissan: JN1 JN8 SJN VSK VNV VWA MDH
            Opel: W0L W0V VXE VXK VSX
            Peugeot: VF3 VR3 VS8
            Polestar: YSM YSR
            Porsche: WP0 WP1
            Renault: VF1 VF2 VF6 VS5 VYS NM1
            Rover: SAR
            Saab: YS3
            Scania: YS2
            SEAT: VSS
            Škoda: TMB
            smart: WME W1A
            SsangYong: KPA KPB KPT
            Subaru: JF1 JF2
            Suzuki: JSA JS2 JS3 TSM VSE MA3
            Tesla: 5YJ 7SA XP7
            Toyota: JTD JTE JTF JTG JTK JTL JTM JTN JT1 JT2 JT3 JT4 SB1 VNK NMT TW1 YAR
            Volkswagen: WVW WVG WV1 WV2 WV3 WV4 WV5 YBW
            Volvo: YV1 YV2 YV3 YV4 YV5
            """;

    private static final Map<String, String> BRANDS = CODES.lines()
            .map(line -> line.split(": "))
            .flatMap(brand -> Arrays.stream(brand[1].split(" ")).map(code -> Map.entry(code, brand[0])))
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));

    private Manufacturers() {}

    /** @param vin as {@link VehicleIdentifiers} writes it */
    static Optional<String> brandOf(String vin) {
        return Optional.ofNullable(BRANDS.get(vin.substring(0, 3)));
    }
}
