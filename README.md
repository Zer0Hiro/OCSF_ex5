# Exercise 5: Layered OCSF Architecture (`ocsf` -> `braude-ocsf-plus` -> Smart Campus Parking)
**Course 61756: Software Engineering Methods | Braude College of Engineering, Karmiel**

## Objective
Master the 3-layer Client-Server architecture step by step: starting from the underlying OCSF engine, moving up to our upgraded reusable `braude-ocsf-plus` framework, and finally plugging in our Smart Campus Parking application (`parking-client`, `parking-common`, `parking-server`, and `MySQL 8.0`).

## Folder Structure
* `חומרי קריאה מקדימים והסברים/`
  * `מדריך_עזר_תקשורת_OCSF_פרוטוקול_ו_Concurrency.docx`: Hebrew reference guide walking progressively through Layers 1, 2, 3 & Concurrency.
  * `Architecture_Diagrams/`: 4 progressive high-resolution PNG diagrams (`01_Layer1_Core_OCSF_Mechanics.png` through `04_Concurrency_Optimistic_Locking.png`).
* `קבצי עבודה לתרגול/`
  * `תרגול 5.docx`: Step-by-step lab instructions with all 4 progressive diagrams + AI workflows (English).
  * `Quick_Checklist_Exercise_5.docx`: Concise 1-page verification checklist (English).
  * `smart-campus-ex5.zip`: Multi-module Maven starter project (extracts cleanly to `ex5/`).
  * `README_TEMPLATE.md`: Repository README template (English).
* `הגשת המטלה/`
  * `ex5_submission_template.docx`: Submission template for Moodle (English).

## Quick Start (3 Minutes)
1. Extract `קבצי עבודה לתרגול/smart-campus-ex5.zip` (creates folder `ex5/`, safe to extract anywhere on Windows).
2. Execute `ex5/sql/schema.sql` in MySQL Workbench or IntelliJ Database Tool Window.
3. Open `ex5/pom.xml` in IntelliJ IDEA Ultimate (**Open** -> **Reload All Maven Projects**).
4. Update your MySQL password in `parking-server/.../DatabaseConfig.java` if different from `root`.
5. Follow **Station 1** in `תרגול 5.docx` to walk progressively through Layers 1 -> 2 -> 3 in IntelliJ before implementing `TODO 1`-`TODO 5`.