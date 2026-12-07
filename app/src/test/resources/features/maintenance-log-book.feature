Feature: The maintenance log book of a vehicle

  Background:
    Given I am logged in as "rider@example.org"
    And a motorcycle "Africa Twin" with 12345 km exists
    And the vehicle "Africa Twin" has the task "Bremsen prüfen" every 6000 km

  Scenario: The log book lists what was recorded
    Given the vehicle "Africa Twin" has a maintenance log on "2026-11-01" at 12000 km with the task "Bremsen prüfen"
    And I open the app
    When I open the vehicle "Africa Twin"
    Then I see the text "Wartungsbuch"
    And I see the text "01.11.2026 · 12.000 km"

  Scenario: Correcting a measured value keeps what the app does not show
    Given the vehicle "Africa Twin" offers the worksheets "Bremsen"
    And the vehicle "Africa Twin" has a maintenance log on "2026-11-01" at 12000 km with the task "Bremsen prüfen", the brake pad front "35" mm and labour cost "60"
    And I open the app
    When I open the vehicle "Africa Twin"
    # Wait for what loads later, so the list does not move under the tap (app#131).
    Then I see the text "Letzte Messwerte"
    When I click "01.11.2026 · 12.000 km"
    Then I see the text "Wartung bearbeiten"
    And I see the text "Letzte Messung: 01.11.2026, 12.000 km"
    When I fill in "Belag vorne" with "3,5"
    And I click "Speichern"
    Then I see the text "Wartung geändert."
    And the backend stored the brake pad front "3.5" mm for "Africa Twin"
    And the backend still has the labour cost "60" for "Africa Twin"

  Scenario: Removing all measured values of an entry (app#148)
    Given the vehicle "Africa Twin" offers the worksheets "Bremsen"
    And the vehicle "Africa Twin" has a maintenance log on "2026-11-01" at 12000 km with the task "Bremsen prüfen", the brake pad front "35" mm and labour cost "60"
    And I open the app
    When I open the vehicle "Africa Twin"
    Then I see the text "Letzte Messwerte"
    When I click "01.11.2026 · 12.000 km"
    Then I see the text "Wartung bearbeiten"
    When I click "Bremsen entfernen"
    And I click "Speichern"
    Then I see the text "Wartung geändert."
    And the backend stored no measurements for "Africa Twin"
    And the backend still has the labour cost "60" for "Africa Twin"

  Scenario: Deleting an entry
    Given the vehicle "Africa Twin" has a maintenance log on "2026-11-01" at 12000 km with the task "Bremsen prüfen"
    And I open the app
    When I open the vehicle "Africa Twin"
    Then I see the text "Wartungsbuch"
    When I click "01.11.2026 · 12.000 km"
    Then I see the text "Wartung bearbeiten"
    When I click "Wartung löschen"
    Then I see the text "Wartung löschen?"
    When I click "Löschen"
    Then I see the text "Wartung gelöscht."
    And the backend stored no maintenance log

  Scenario: An entry deleted in the web app meanwhile
    Given the vehicle "Africa Twin" has a maintenance log on "2026-11-01" at 12000 km with the task "Bremsen prüfen"
    And I open the app
    When I open the vehicle "Africa Twin"
    Then I see the text "Wartungsbuch"
    When the maintenance log at 12000 km was deleted in the web app
    And I click "01.11.2026 · 12.000 km"
    Then I see the text "Der Eintrag wurde in der Web-App gelöscht."

  Scenario: Without a connection the log book can be read but not changed
    Given the vehicle "Africa Twin" has a maintenance log on "2026-11-01" at 12000 km with the task "Bremsen prüfen"
    And I open the app
    And I open the vehicle "Africa Twin"
    # Seen once with a connection: the log book is kept on the device.
    And I see the text "01.11.2026 · 12.000 km"
    And I go back
    And I have no connection
    When I open the vehicle "Africa Twin"
    Then I see the text "01.11.2026 · 12.000 km"
    When I click "01.11.2026 · 12.000 km"
    Then I see the text "Bearbeiten geht nur mit Verbindung."
