package dev.sieve.ingest.ukpsc;

import dev.sieve.core.model.Address;
import dev.sieve.ingest.CsvRows;
import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Reads Companies House's free company data product, the CSV of every live company on the register,
 * for the companies asked for. The PSC register gives only a company's number, so the name,
 * registered office and status come from here. A company missing from the file has been dissolved
 * or struck off.
 */
final class BasicCompanyData {

    /**
     * What the register says about a live company.
     *
     * @param number the company number
     * @param name the company name
     * @param previousNames the names it had before, latest first
     * @param address the registered office, or {@code null}
     * @param category the kind of company, such as "Private Limited Company"
     * @param status the status, such as "Active"
     * @param incorporated the date of incorporation as the file writes it (dd/MM/yyyy)
     */
    record Company(
            String number,
            String name,
            List<String> previousNames,
            Address address,
            String category,
            String status,
            String incorporated) {}

    private BasicCompanyData() {}

    /**
     * Reads the companies asked for from the CSV.
     *
     * @param reader the CSV, header first
     * @param numbers the company numbers wanted
     * @return the companies found, by number
     * @throws IOException if reading fails or the header lacks a needed column
     */
    static Map<String, Company> read(BufferedReader reader, Set<String> numbers)
            throws IOException {
        String header = reader.readLine();
        if (header == null) {
            throw new IOException("Companies House company data: empty file");
        }
        List<String> columns = new ArrayList<>();
        for (String column : CsvRows.parse(header).get(0)) {
            columns.add(column.strip().replace("﻿", ""));
        }
        int number = required(columns, "CompanyNumber");
        int name = required(columns, "CompanyName");
        int line1 = columns.indexOf("RegAddress.AddressLine1");
        int line2 = columns.indexOf("RegAddress.AddressLine2");
        int town = columns.indexOf("RegAddress.PostTown");
        int county = columns.indexOf("RegAddress.County");
        int country = columns.indexOf("RegAddress.Country");
        int postcode = columns.indexOf("RegAddress.PostCode");
        int category = columns.indexOf("CompanyCategory");
        int status = columns.indexOf("CompanyStatus");
        int incorporated = columns.indexOf("IncorporationDate");
        List<Integer> previous = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            int index = columns.indexOf("PreviousName_" + i + ".CompanyName");
            if (index >= 0) {
                previous.add(index);
            }
        }

        Map<String, Company> found = new HashMap<>();
        String line;
        while ((line = reader.readLine()) != null && found.size() < numbers.size()) {
            List<List<String>> rows = CsvRows.parse(line);
            if (rows.isEmpty()) {
                continue;
            }
            List<String> row = rows.get(0);
            String companyNumber = field(row, number);
            if (companyNumber == null) {
                continue;
            }
            companyNumber = companyNumber.toUpperCase(Locale.ROOT);
            if (!numbers.contains(companyNumber)) {
                continue;
            }
            List<String> previousNames = new ArrayList<>();
            for (int index : previous) {
                String value = field(row, index);
                if (value != null) {
                    previousNames.add(value);
                }
            }
            found.put(
                    companyNumber,
                    new Company(
                            companyNumber,
                            field(row, name),
                            previousNames,
                            address(
                                    field(row, line1),
                                    field(row, line2),
                                    field(row, town),
                                    field(row, county),
                                    field(row, country),
                                    field(row, postcode)),
                            field(row, category),
                            field(row, status),
                            field(row, incorporated)));
        }
        return found;
    }

    private static Address address(
            String line1,
            String line2,
            String town,
            String county,
            String country,
            String postcode) {
        if (line1 == null && town == null && postcode == null) {
            return null;
        }
        StringJoiner street = new StringJoiner(", ");
        if (line1 != null) {
            street.add(line1);
        }
        if (line2 != null) {
            street.add(line2);
        }
        StringJoiner full = new StringJoiner(", ");
        for (String part : new String[] {line1, line2, town, county, postcode, country}) {
            if (part != null) {
                full.add(part);
            }
        }
        return new Address(
                street.length() == 0 ? null : street.toString(),
                town,
                county,
                postcode,
                "United Kingdom",
                full.toString());
    }

    private static int required(List<String> columns, String name) throws IOException {
        int index = columns.indexOf(name);
        if (index < 0) {
            throw new IOException(
                    "Companies House company data: no " + name + " column in " + columns);
        }
        return index;
    }

    private static String field(List<String> row, int index) {
        if (index < 0 || index >= row.size()) {
            return null;
        }
        String value = row.get(index).strip();
        return value.isEmpty() ? null : value;
    }
}
