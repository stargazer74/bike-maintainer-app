Feature: Own target values of a vehicle (Epic backend#192, app#117)

  Background:
    Given I am logged in as "rider@example.org"
    And a motorcycle "Africa Twin" with 12345 km exists
    And the vehicle "Africa Twin" has the task "Zündkerzen prüfen" every 6000 km

  Scenario: A target value linked to a ticked task is suggested and its value is sent
    Given the vehicle "Africa Twin" offers the worksheets "Bremsen"
    And the vehicle "Africa Twin" has the own target value "Elektrodenabstand" in "mm" from "0.6" to "0.7" for the task "Zündkerzen prüfen"
    And I open the app
    When I open the vehicle "Africa Twin"
    And I click "Wartung erfassen"
    # The server offers CUSTOM besides the brakes; the fixed templates stay available.
    Then I see a button "Bremsen hinzufügen"
    When I fill in "Elektrodenabstand (mm)" with "0,8"
    Then I see the text "außerhalb Soll"
    When I click "Speichern"
    Then I see the text "Wartung gespeichert."
    And the backend stored the measured value "0.8" for "Elektrodenabstand"
    And I see the text "Letzte Messwerte"
    And I see the text "0,8 mm"

  Scenario: A target value without a task is added by hand, with its last value as a hint
    Given the vehicle "Africa Twin" has the own target value "Leerlaufdrehzahl" in "U/min" from "1100" to "1300"
    And "Leerlaufdrehzahl" was measured with "1200" at 12000 km
    And I open the app
    When I open the vehicle "Africa Twin"
    And I click "Wartung erfassen"
    Then I do not see the text "Leerlaufdrehzahl (U/min)"
    When I click "Eigenen Sollwert messen"
    And I click "Leerlaufdrehzahl (U/min)"
    Then I see the text "zuletzt 1200"
    When I fill in "Leerlaufdrehzahl (U/min)" with "1250"
    And I click "Speichern"
    Then I see the text "Wartung gespeichert."
    And the backend stored the measured value "1250" for "Leerlaufdrehzahl"

  Scenario: A value of an own target value recorded without a connection is sent later
    Given the vehicle "Africa Twin" has the own target value "Frostschutz" in "°C" from "-" to "-25"
    And I open the app
    And I open the vehicle "Africa Twin"
    # The page keeps the target values for offline use once it shows them.
    And I see the text "Frostschutz"
    And I have no connection
    When I click "Wartung erfassen"
    And I click "Eigenen Sollwert messen"
    And I click "Frostschutz (°C)"
    And I fill in "Frostschutz (°C)" with "-30"
    And I click "Speichern"
    Then I see the text "Wartung auf dem Gerät gespeichert"
    When the connection is back
    And the app sends what it kept on the device
    Then the backend stored the measured value "-30" for "Frostschutz"

  Scenario: Creating an own target value in the app
    Given I open the app
    When I open the vehicle "Africa Twin"
    And I click "Eigene Sollwerte verwalten"
    And I click "Eigenen Sollwert hinzufügen"
    And I fill in "Bezeichnung" with "Elektrodenabstand"
    And I fill in "Einheit" with "mm"
    And I fill in "Mindestwert" with "0,6"
    And I fill in "Höchstwert" with "0,7"
    And I select "Zündkerzen prüfen" in "Bei Aufgabe vorschlagen"
    And I click "Speichern"
    Then I see the text "Elektrodenabstand gespeichert."
    And I see the text "Soll 0,6–0,7 mm"
    And I see the text "bei „Zündkerzen prüfen“"
    And the backend has the own target value "Elektrodenabstand" in "mm" from "0.6" to "0.7"

  Scenario: A target value needs at least one limit
    Given I open the app
    When I open the vehicle "Africa Twin"
    And I click "Eigene Sollwerte verwalten"
    And I click "Eigenen Sollwert hinzufügen"
    And I fill in "Bezeichnung" with "Leerlaufdrehzahl"
    And I fill in "Einheit" with "U/min"
    And I click "Speichern"
    Then I see the text "Gib einen Mindestwert, einen Höchstwert oder beide ein."
    And the backend has no own target value "Leerlaufdrehzahl"

  Scenario: Changing an own target value
    Given the vehicle "Africa Twin" has the own target value "Leerlaufdrehzahl" in "U/min" from "1100" to "1300"
    And I open the app
    When I open the vehicle "Africa Twin"
    And I click "Eigene Sollwerte verwalten"
    And I click "Leerlaufdrehzahl"
    And I fill in "Höchstwert" with "1250"
    And I click "Speichern"
    Then I see the text "Leerlaufdrehzahl geändert."
    And the backend has the own target value "Leerlaufdrehzahl" in "U/min" from "1100" to "1250"

  Scenario: Deleting a target value without measurements
    Given the vehicle "Africa Twin" has the own target value "Leerlaufdrehzahl" in "U/min" from "1100" to "1300"
    And I open the app
    When I open the vehicle "Africa Twin"
    And I click "Eigene Sollwerte verwalten"
    And I click "Leerlaufdrehzahl"
    And I click "Sollwert löschen"
    And I click "Löschen"
    Then I see the text "Leerlaufdrehzahl gelöscht."
    And I see the text "Noch keine eigenen Sollwerte."
    And the backend has no own target value "Leerlaufdrehzahl"

  Scenario: A target value with measurements is archived and can be restored
    Given the vehicle "Africa Twin" has the own target value "Leerlaufdrehzahl" in "U/min" from "1100" to "1300"
    And "Leerlaufdrehzahl" was measured with "1200" at 12000 km
    And I open the app
    When I open the vehicle "Africa Twin"
    And I click "Eigene Sollwerte verwalten"
    And I click "Leerlaufdrehzahl"
    And I click "Sollwert löschen"
    And I click "Löschen"
    Then I see the text "Leerlaufdrehzahl hat Messwerte und wurde archiviert."
    And the own target value "Leerlaufdrehzahl" is archived on the backend
    When I click "Leerlaufdrehzahl wiederherstellen"
    Then I see the text "Leerlaufdrehzahl wiederhergestellt."
    And the backend has the own target value "Leerlaufdrehzahl" in "U/min" from "1100" to "1300"
