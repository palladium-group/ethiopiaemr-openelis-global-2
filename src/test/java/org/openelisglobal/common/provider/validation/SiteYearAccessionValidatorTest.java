package org.openelisglobal.common.provider.validation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.provider.validation.IAccessionNumberValidator.ValidationResults;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.program.valueholder.ServiceCategory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * SITEYEARNUM numbers without a site prefix, and numbers issued under a prefix
 * the site has since dropped (legacy prefixes), which stay valid but are never
 * generated again.
 */
public class SiteYearAccessionValidatorTest extends BaseWebContextSensitiveTest {

    private static final String LEGACY = "DEV01";

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbcTemplate;
    private String oldPrefix;
    private String oldLegacy;
    private String oldValidate;
    private String year;

    @Before
    public void init() {
        jdbcTemplate = new JdbcTemplate(dataSource);
        ConfigurationProperties config = ConfigurationProperties.getInstance();
        oldPrefix = config.getPropertyValue(Property.ACCESSION_NUMBER_PREFIX);
        oldLegacy = config.getPropertyValue(Property.LEGACY_ACCESSION_NUMBER_PREFIXES);
        oldValidate = config.getPropertyValue(Property.ACCESSION_NUMBER_VALIDATE);
        config.setPropertyValue(Property.ACCESSION_NUMBER_PREFIX, "");
        config.setPropertyValue(Property.LEGACY_ACCESSION_NUMBER_PREFIXES, LEGACY);
        config.setPropertyValue(Property.ACCESSION_NUMBER_VALIDATE, "true");
        year = DateUtil.getTwoDigitYear();
        deleteUnprefixedCounters();
    }

    @After
    public void tearDown() {
        deleteUnprefixedCounters();
        ConfigurationProperties config = ConfigurationProperties.getInstance();
        config.setPropertyValue(Property.ACCESSION_NUMBER_PREFIX, oldPrefix);
        config.setPropertyValue(Property.LEGACY_ACCESSION_NUMBER_PREFIXES, oldLegacy);
        config.setPropertyValue(Property.ACCESSION_NUMBER_VALIDATE, oldValidate);
    }

    @Test
    public void blankPrefixGeneratesYearAndNumberOnly() {
        SiteYearAccessionValidator validator = new SiteYearAccessionValidator();

        String first = validator.getNextAvailableAccessionNumber("", true);
        String second = validator.getNextAvailableAccessionNumber("", true);

        assertEquals("", validator.getPrefix());
        assertEquals(year + "0000000000001", first);
        assertEquals(year + "0000000000002", second);
        assertEquals(ValidationResults.SUCCESS, validator.validFormat(first, true));
    }

    @Test
    public void blankPrefixServiceCategoryNumbersStartWithTheCategory() {
        SiteYearAccessionValidator validator = new SiteYearAccessionValidator();

        String heme = validator.incrementServiceCategoryAccessionNumber(ServiceCategory.HEMATOPATHOLOGY);

        assertEquals("HEME" + year + "000000001", heme);
        assertEquals(15, heme.length());
        assertEquals(ValidationResults.SUCCESS, validator.validFormat(heme, true));
    }

    @Test
    public void numbersIssuedUnderALegacyPrefixStayValid() {
        SiteYearAccessionValidator validator = new SiteYearAccessionValidator();

        assertEquals(ValidationResults.SUCCESS, validator.validFormat(LEGACY + year + "0000000003233", true));
        assertEquals(ValidationResults.SUCCESS, validator.validFormat(LEGACY + "250000000000021", false));
        assertEquals(ValidationResults.SUCCESS, validator.validFormat(LEGACY + "HEME" + year + "000000007", true));
        assertEquals(ValidationResults.SUCCESS, validator.validFormat(LEGACY + "PATH" + year + "000000002", true));
    }

    @Test
    public void legacyPrefixIsNeverUsedForNewNumbers() {
        SiteYearAccessionValidator validator = new SiteYearAccessionValidator();

        assertFalse(validator.getNextAvailableAccessionNumber("", true).startsWith(LEGACY));
        assertFalse(
                validator.incrementServiceCategoryAccessionNumber(ServiceCategory.CYTOPATHOLOGY).startsWith(LEGACY));
    }

    @Test
    public void legacyNumbersStillGetTheirFormatChecked() {
        SiteYearAccessionValidator validator = new SiteYearAccessionValidator();

        assertEquals(ValidationResults.LENGTH_FAIL, validator.validFormat(LEGACY + year + "00000003233", true));
        assertEquals(ValidationResults.FORMAT_FAIL, validator.validFormat(LEGACY + year + "00000000032A3", true));
        assertNotEquals(ValidationResults.SUCCESS, validator.validFormat(LEGACY + "10" + "0000000003233", true));
    }

    @Test
    public void unknownPrefixIsRejected() {
        SiteYearAccessionValidator validator = new SiteYearAccessionValidator();

        assertNotEquals(ValidationResults.SUCCESS, validator.validFormat("XYZ01" + year + "0000000003233", true));
    }

    @Test
    public void oldPrefixIsRejectedWhenNotListedAsLegacy() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.LEGACY_ACCESSION_NUMBER_PREFIXES, "");
        SiteYearAccessionValidator validator = new SiteYearAccessionValidator();

        assertNotEquals(ValidationResults.SUCCESS, validator.validFormat(LEGACY + year + "0000000003233", true));
    }

    @Test
    public void severalLegacyPrefixesCanBeListed() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.LEGACY_ACCESSION_NUMBER_PREFIXES,
                " OLD9 , " + LEGACY + " ");
        SiteYearAccessionValidator validator = new SiteYearAccessionValidator();

        assertEquals(ValidationResults.SUCCESS, validator.validFormat("OLD9" + year + "0000000000001", true));
        assertEquals(ValidationResults.SUCCESS, validator.validFormat(LEGACY + year + "0000000000001", true));
    }

    @Test
    public void currentPrefixStillWorksWhenOneIsSet() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.ACCESSION_NUMBER_PREFIX, "TST01");
        SiteYearAccessionValidator validator = new SiteYearAccessionValidator();

        assertEquals(ValidationResults.SUCCESS, validator.validFormat("TST01" + year + "0000000000001", true));
        assertEquals(ValidationResults.SUCCESS, validator.validFormat(LEGACY + year + "0000000000001", true));
        assertNotEquals(ValidationResults.SUCCESS, validator.validFormat(year + "0000000000001", true));
    }

    @Test
    public void validationOffAcceptsAnythingWithoutBlacklistedCharacters() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.ACCESSION_NUMBER_VALIDATE, "false");
        SiteYearAccessionValidator validator = new SiteYearAccessionValidator();

        assertEquals(ValidationResults.SUCCESS, validator.validFormat("ANYTHING1", true));
        assertTrue(validator.validFormat("bad;value", true) != ValidationResults.SUCCESS);
    }

    @Test
    public void formatMessageShowsTheRealNumberLength() {
        SiteYearAccessionValidator validator = new SiteYearAccessionValidator();

        String message = validator.getInvalidFormatMessage(ValidationResults.FORMAT_FAIL);

        assertTrue(message, message.matches("(?s).*[^#]#{13}[^#].*"));
        assertTrue(message, message.matches("(?s).*\\b" + year + "0{12}1\\b.*"));
    }

    @Test
    public void formatMessageIncludesTheCurrentPrefix() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.ACCESSION_NUMBER_PREFIX, "TST01");
        SiteYearAccessionValidator validator = new SiteYearAccessionValidator();

        String message = validator.getInvalidFormatMessage(ValidationResults.FORMAT_FAIL);

        assertTrue(message, message.matches("(?s).*\\bTST01" + year + "0{12}1\\b.*"));
    }

    private void deleteUnprefixedCounters() {
        jdbcTemplate.update("DELETE FROM accession_number_info WHERE prefix IN (?, ?, ?, ?)", year, "HEME" + year,
                "CYTO" + year, "PATH" + year);
    }
}
