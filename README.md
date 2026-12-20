# SmartDocs – The Invoice That Almost Got Paid
Created by: Shaik Rufiya

Project Overview
SmartDocs is a web application designed to help a city council accounts team check supplier invoices.
The user uploads an invoice, and the application uses a local AI model to read the invoice details. It then checks the financial calculations and looks for possible duplicate invoices.
The application helps the accounts team identify invoices that are ready for human review and invoices that need further checking.
Important: SmartDocs never approves or pays an invoice automatically. The final decision is always made by a human.
* Demo Video (3–5 minutes): https://drive.google.com/file/d/1_RrOBSYG9RbNOoUHGY62Q1LNaO7MVGZ8/view?usp=sharing
* AI Chat Transcripts: https://drive.google.com/file/d/1c5KyzYsuyELr5GC-tQu4uspjA2Rmv9jT/view?usp=sharing
* Live Application: Not deployed. Please refer to the Known Limitations section.

1. Problem I Wanted to Solve
Accounts teams receive many supplier invoices in PDF and scanned formats. Employees often enter invoice details manually, which can lead to mistakes.
For example:
- An incorrect invoice amount may go unnoticed.
- Important information, such as the invoice number, may be missing.
- The same invoice may be processed more than once.
I wanted to build a tool that could reduce these mistakes and help employees check invoices more easily.
My main idea was:
"AI reads the invoice. Java checks the information. A human makes the final decision."

2. Questions and Assumptions
I did not contact the challenge team before starting the project because of the limited time. Instead, I documented the questions I would ask and the assumptions I made.
Some important questions I would ask are:
1. How should the system identify duplicate invoices?
2. Who should be allowed to review invoices?
3. Should invoice information remain on the council's computer?
4. What should happen when the AI extracts incorrect information?
5. What invoice formats, languages and currencies should be supported?
6. Can the system connect to an existing vendor or purchase-order database?

Assumptions I made
- Invoices are mainly in English.
- My test invoices use INR currency.
- Test invoices contain printed text, not handwriting.
- Two invoices are considered possible duplicates when they belong to the same vendor and have the same invoice number.
- A human clerk must make the final decision.
- Invoice information should stay on the local computer.
- All test invoices are fictional.
More details are available in `docs/QUESTIONS_AND_ASSUMPTIONS.md`.

3. Features I Developed
Invoice Upload
Users can upload invoice files in supported formats. The application checks the uploaded file and rejects invalid or unsupported content.

# Invoice Data Extraction
The application extracts details such as:
- Vendor name
- Invoice number
- Invoice date and due date
- Purchase order number
- Currency
- Subtotal, tax and discount
- Grand total
- Invoice line items
If information is missing or unclear, the application should not guess it.

Financial Validation
Java validation logic checks the invoice details, including:
- Required information
- Quantity multiplied by unit price
- Subtotal
- Tax, when the tax rate is available
- Grand total
Duplicate Detection
The application checks whether a similar invoice from the same vendor has already been uploaded.

Invoice Dashboard
The dashboard displays invoice records and their current processing statuses.

Human Review
The system is designed to allow a clerk to review invoice information and record a decision.

4. Invoice Statuses
# The application uses different statuses to help the user understand the result.
- READY_FOR_REVIEW: The automatic checks passed. A human still needs to review the invoice.
- NEEDS_REVIEW: Some information is missing or unclear.
- DUPLICATE_WARNING: A possible duplicate invoice was found.
- VALIDATION_FAILED: One or more financial calculations are incorrect.
- EXTRACTION_FAILED: The application could not read or recognise the document as an invoice.
- PROCESSING: The invoice is still being processed.
A ready-for-review status does not mean the invoice is approved.

5. How the Application Works
# The processing flow is:
1. The user uploads an invoice through the web application.
2. The Spring Boot backend receives the file.
3. Apache PDFBox extracts text from the PDF.
4. Ollama runs the Qwen 2.5 1.5B local AI model to identify invoice details.
5. Java checks the extracted information.
6. The application validates the calculations.
7. It checks for possible duplicate invoices.
8. The invoice details and status are saved in the H2 database.
9. The result is displayed on the dashboard.

# How I Handle AI Results
I do not directly trust everything returned by the AI model.
I added checks to make the extraction safer:
- Grounding: Extracted values are checked against the original invoice text.
- Validation: Java checks the required fields and financial calculations.
- Invoice number checks: An ordinary heading such as "INVOICE" should not be accepted as an invoice number.
- Fallback: If AI extraction is unavailable or returns an unusable response, the application can use a rule-based reader where supported.
The AI provides suggested information, but Java validation and human review help reduce the risk of incorrect results.

6. Technologies Used
- Java 21
- Spring Boot
- Spring Data JPA and Hibernate
- H2 Database
- Apache PDFBox
- Ollama
- Qwen 2.5 1.5B
- HTML
- CSS
- JavaScript
- Maven
I selected a local AI model so invoice information could be processed on the same computer instead of sending it to an external AI service.

7. How to Run the Project
# Requirements
- Java 21
- Ollama
- Maven (or the included Maven wrapper)

# Step 1: Download the AI model
Open your terminal and run:
```bash
ollama pull qwen2.5:1.5b
```
# Step 2: Start the Spring Boot application
Open the project folder in your terminal and run:
```powershell
.\mvnw.cmd spring-boot:run
```
# Step 3: Open the application
Once the application starts, open:
`http://localhost:8080`
You can now upload a sample invoice and test the application.
The sample invoices are available in the `test-invoices/` folder.

8. Testing
I created fictional invoices with different details to test the application.
I tested scenarios such as:
- Normal invoices with correct amounts.
- Invoices with missing invoice numbers.
- Duplicate invoices.
- Incorrect grand totals.
- Different vendors using the same invoice number.
- Missing vendor information.
- Incorrect line-item calculations.
- Corrupted PDF files.
- Poor-quality scanned documents.
- Documents that were not invoices.
During testing, I found problems with invoice number extraction and the handling of documents that were not invoices.
I improved the extraction checks and tested the documents again.
The detailed test results are available in `docs/VERIFICATION_LOG.md`.

9. Known Limitations
The project is a working prototype, but it still has some limitations.
* No OCR: Scanned images and scanned PDFs cannot currently be read.
* Processing time: AI extraction can take around one minute per invoice on my laptop.
* AI accuracy: A small AI model may sometimes extract incorrect information. Human review is still necessary.
* Long invoices: The AI processes only the first 6,000 characters of invoice text.
* Duplicate detection: Similar vendor names and credit notes are not fully handled.
* Login: User authentication and role-based access are not implemented.
* Deployment: The application is not deployed online because the local AI model needs a computer to run.
* Data security:  Files and the local database are not encrypted.
I have documented these limitations instead of claiming that the application is production-ready.

10. How I Used AI Tools During Development
I used Claude as a coding assistant and learning guide while developing this project.
It helped me with:
- Planning the application structure.
- Understanding Spring Boot components.
- Writing and explaining code.
- Identifying and fixing errors.
- Integrating the local AI model.
- Improving invoice extraction and validation.
I ran the application on my own computer, tested different invoices and shared the errors I encountered while developing it.
I also learned that AI-generated information should not be trusted without validation.

11. What I Would Improve Next
If I had more time, I would like to:
1. Add OCR support for scanned invoices.
2. Improve processing speed using background jobs.
3. Add user login and different access roles.
4. Write more automated tests using JUnit.
5. Improve duplicate detection.
6. Connect the application to vendor and purchase-order records.
7. Support long and multi-page invoices.
8. Improve data security with encryption and proper access control.

12. Demo Video
The demo video shows the application running locally, uploading an invoice, extracting information, checking financial calculations and identifying duplicate invoices.
Demo Video: 
Thank you for taking the time to review my project.
