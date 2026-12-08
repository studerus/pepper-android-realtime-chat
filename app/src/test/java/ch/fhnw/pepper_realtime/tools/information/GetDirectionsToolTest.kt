package ch.fhnw.pepper_realtime.tools.information

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GetDirectionsToolTest {

    private val tool = GetDirectionsTool()

    @Test
    fun `request payload stays strictly in Essentials tier and enforces time constraints`() {
        val drivePayload = tool.buildRequestPayload(
            origin = "Brugg AG",
            destination = "Zürich HB",
            travelMode = "DRIVE",
            departureTime = "2026-12-08T14:30:00Z",
            arrivalTime = "2026-12-08T15:30:00Z",
            alternatives = false,
            languageCode = "de-CH"
        )
        assertEquals("DRIVE", drivePayload.getString("travelMode"))
        assertEquals("METRIC", drivePayload.getString("units"))
        assertEquals("de-CH", drivePayload.getString("languageCode"))
        assertFalse("Must not set TRAFFIC_AWARE (Pro tier)", drivePayload.has("routingPreference"))
        assertFalse("arrivalTime is only valid for TRANSIT", drivePayload.has("arrivalTime"))
        assertEquals("2026-12-08T14:30:00Z", drivePayload.getString("departureTime"))
        assertFalse(drivePayload.has("computeAlternativeRoutes"))

        val transitPayload = tool.buildRequestPayload(
            origin = "Brugg AG",
            destination = "Zürich HB",
            travelMode = "TRANSIT",
            departureTime = "2026-12-08T14:00:00Z",
            arrivalTime = "2026-12-08T15:00:00Z",
            alternatives = true,
            languageCode = "de"
        )
        assertTrue(transitPayload.getBoolean("computeAlternativeRoutes"))
        assertEquals("2026-12-08T15:00:00Z", transitPayload.getString("arrivalTime"))
        assertFalse("Must not send both departureTime and arrivalTime", transitPayload.has("departureTime"))

        assertTrue(tool.fieldMaskFor("TRANSIT").contains("transitDetails"))
        assertFalse(tool.fieldMaskFor("DRIVE").contains("transitDetails"))
        assertFalse(tool.fieldMaskFor("DRIVE").contains("polyline"))
    }

    @Test
    fun `parses transit response with transfers and multiple connections`() {
        val sampleResponse = JSONObject(
            """
            {
              "routes": [
                {
                  "duration": "1740s",
                  "distanceMeters": 34200,
                  "localizedValues": {
                    "duration": {"text": "29 mins"},
                    "distance": {"text": "34.2 km"}
                  },
                  "legs": [
                    {
                      "steps": [
                        {
                          "travelMode": "WALK",
                          "distanceMeters": 220,
                          "staticDuration": "180s",
                          "localizedValues": {
                            "distance": {"text": "220 m"},
                            "staticDuration": {"text": "3 mins"}
                          },
                          "navigationInstruction": {"instructions": "Walk to Brugg AG"}
                        },
                        {
                          "travelMode": "TRANSIT",
                          "transitDetails": {
                            "stopDetails": {
                              "departureStop": {"name": "Brugg AG"},
                              "arrivalStop": {"name": "Zürich HB"},
                              "departureTime": "2026-12-08T13:12:00Z",
                              "arrivalTime": "2026-12-08T13:41:00Z"
                            },
                            "localizedValues": {
                              "departureTime": {"time": {"text": "14:12"}},
                              "arrivalTime": {"time": {"text": "14:41"}}
                            },
                            "headsign": "Zürich Flughafen",
                            "stopCount": 2,
                            "transitLine": {
                              "nameShort": "IR36",
                              "vehicle": {"name": {"text": "Train"}}
                            }
                          }
                        }
                      ]
                    }
                  ]
                },
                {
                  "duration": "2040s",
                  "distanceMeters": 35100,
                  "localizedValues": {
                    "duration": {"text": "34 mins"},
                    "distance": {"text": "35.1 km"}
                  },
                  "legs": [
                    {
                      "steps": [
                        {
                          "travelMode": "TRANSIT",
                          "transitDetails": {
                            "stopDetails": {
                              "departureStop": {"name": "Brugg AG"},
                              "arrivalStop": {"name": "Baden"}
                            },
                            "localizedValues": {
                              "departureTime": {"time": {"text": "14:27"}},
                              "arrivalTime": {"time": {"text": "14:36"}}
                            },
                            "headsign": "Winterthur",
                            "stopCount": 2,
                            "transitLine": {"nameShort": "S12"}
                          }
                        },
                        {
                          "travelMode": "TRANSIT",
                          "transitDetails": {
                            "stopDetails": {
                              "departureStop": {"name": "Baden"},
                              "arrivalStop": {"name": "Zürich HB"}
                            },
                            "localizedValues": {
                              "departureTime": {"time": {"text": "14:41"}},
                              "arrivalTime": {"time": {"text": "15:01"}}
                            },
                            "headsign": "Zürich HB",
                            "stopCount": 1,
                            "transitLine": {"nameShort": "IR16"}
                          }
                        }
                      ]
                    }
                  ]
                }
              ]
            }
            """.trimIndent()
        )

        val parsed = tool.parseRoutesResponse(
            data = sampleResponse,
            origin = "Bahnhof Brugg AG",
            destination = "Zürich HB",
            requestedMode = "TRANSIT"
        )

        assertEquals("TRANSIT", parsed.effectiveMode)
        assertEquals(2, parsed.routes.size)

        val direct = parsed.routes[0]
        assertTrue(direct.isTransit)
        assertEquals("14:12", direct.departureTime)
        assertEquals("14:41", direct.arrivalTime)
        assertEquals(0, direct.transferCount)
        assertEquals(2, direct.steps.size)
        assertEquals("IR36", direct.steps[1].badge)
        assertEquals("Brugg AG → Zürich HB", direct.steps[1].title)

        val withTransfer = parsed.routes[1]
        assertEquals(1, withTransfer.transferCount)
        assertEquals("14:27", withTransfer.departureTime)
        assertEquals("15:01", withTransfer.arrivalTime)

        val llmRoutes = parsed.llmPayload.getJSONArray("routes")
        assertEquals(2, llmRoutes.length())
        assertEquals("IR36", llmRoutes.getJSONObject(0).getJSONArray("steps").getJSONObject(1).getString("line"))
    }

    @Test
    fun `walk-only transit response automatically switches effective mode to WALK`() {
        val walkOnlyTransit = JSONObject(
            """
            {
              "routes": [
                {
                  "duration": "360s",
                  "distanceMeters": 450,
                  "legs": [
                    {
                      "steps": [
                        {
                          "travelMode": "WALK",
                          "distanceMeters": 200,
                          "staticDuration": "160s",
                          "navigationInstruction": {"instructions": "Head east on Bahnhofstrasse"}
                        },
                        {
                          "travelMode": "WALK",
                          "distanceMeters": 250,
                          "staticDuration": "200s",
                          "navigationInstruction": {"instructions": "Turn right onto Klosterzelgstrasse"}
                        }
                      ]
                    }
                  ]
                }
              ]
            }
            """.trimIndent()
        )

        val parsed = tool.parseRoutesResponse(
            data = walkOnlyTransit,
            origin = "Bahnhof Brugg",
            destination = "FHNW Campus",
            requestedMode = "TRANSIT"
        )

        assertEquals("WALK", parsed.effectiveMode)
        assertEquals("WALK", parsed.llmPayload.getString("travel_mode"))
        assertEquals(1, parsed.routes.size)
        assertFalse(parsed.routes[0].isTransit)
        assertEquals("6 min", parsed.routes[0].durationText)
        assertEquals("450 m", parsed.routes[0].distanceText)
        assertEquals(2, parsed.routes[0].steps.size)
    }

    @Test
    fun `empty routes list returns clean message without throwing`() {
        val parsed = tool.parseRoutesResponse(
            data = JSONObject("""{"routes":[]}"""),
            origin = "A",
            destination = "B",
            requestedMode = "DRIVE"
        )
        assertTrue(parsed.routes.isEmpty())
        assertTrue(parsed.llmPayload.getString("message").contains("No routes found"))
    }

    @Test
    fun `merges consecutive mini walk steps in transit and normalizes newlines`() {
        val response = JSONObject(
            """
            {
              "routes": [
                {
                  "duration": "1680s",
                  "distanceMeters": 31600,
                  "legs": [
                    {
                      "steps": [
                        {"travelMode": "WALK", "distanceMeters": 93, "staticDuration": "60s"},
                        {"travelMode": "WALK", "distanceMeters": 27, "staticDuration": "120s", "navigationInstruction": {"instructions": "Hier einsteigen:\nAarauerstrasse"}},
                        {
                          "travelMode": "TRANSIT",
                          "transitDetails": {
                            "stopDetails": {"departureStop": {"name": "Brugg"}, "arrivalStop": {"name": "Zürich HB"}},
                            "localizedValues": {
                              "departureTime": {"time": {"text": "22:00"}},
                              "arrivalTime": {"time": {"text": "22:24"}}
                            },
                            "transitLine": {"nameShort": "IR36"}
                          }
                        },
                        {"travelMode": "WALK", "distanceMeters": 1, "staticDuration": "60s"}
                      ]
                    }
                  ]
                }
              ]
            }
            """.trimIndent()
        )

        val parsed = tool.parseRoutesResponse(response, "Brugg", "Zürich HB", "TRANSIT")
        val steps = parsed.routes.single().steps
        // Two leading walks merged into one, trailing 1m empty walk dropped.
        assertEquals(2, steps.size)
        assertEquals("Hier einsteigen: · Aarauerstrasse", steps[0].title)
        assertEquals("3 min · 120 m", steps[0].subtitle)
        assertEquals("IR36", steps[1].badge)
    }
}
