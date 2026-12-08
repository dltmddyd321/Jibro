import Foundation
import JibroShared

/// Swift implementation of the Kotlin `StationRepository` interface, which Swift sees as a protocol.
/// Android reads stationList.json from assets; iOS reads the same file from the app bundle.
final class BundleStationRepository: StationRepository {
    private lazy var stations: [SubwayStation] = Self.loadStations()

    func getSubwayStations() -> [SubwayStation] {
        stations
    }

    /// Shape of stationList.json. Decoded with Swift's Codable, then turned into the Kotlin model.
    private struct StationFile: Decodable {
        let DATA: [Row]

        struct Row: Decodable {
            let line, name, station_nm_chn, station_nm_jpn, station_nm_eng: String
            let fr_code, station_cd, bldn_id: String
            let lat, lng: Double
        }
    }

    private static func loadStations() -> [SubwayStation] {
        guard
            let url = Bundle.main.url(forResource: "stationList", withExtension: "json"),
            let data = try? Data(contentsOf: url),
            let file = try? JSONDecoder().decode(StationFile.self, from: data)
        else { return [] }

        // Kotlin data class constructor → Swift initializer with one label per property.
        return file.DATA.map { row in
            SubwayStation(
                line: row.line,
                name: row.name,
                station_nm_chn: row.station_nm_chn,
                station_nm_jpn: row.station_nm_jpn,
                station_nm_eng: row.station_nm_eng,
                fr_code: row.fr_code,
                station_cd: row.station_cd,
                bldn_id: row.bldn_id,
                lat: row.lat,
                lng: row.lng
            )
        }
    }
}
