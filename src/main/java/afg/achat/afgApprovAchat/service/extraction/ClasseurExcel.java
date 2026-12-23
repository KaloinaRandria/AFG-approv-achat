package afg.achat.afgApprovAchat.service.extraction;

import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Classeur Excel d'une extraction. Nombres et dates gardent leur type (calculs et tris possibles) ;
 * un texte reste un texte, même s'il commence par « = » : aucune formule ne vient des données.
 */
public class ClasseurExcel {

    private static final int TEXTE_MAX = SpreadsheetVersion.EXCEL2007.getMaxTextLength();
    private static final int LARGEUR_MIN = 10;
    private static final int LARGEUR_MAX = 60;

    private final Workbook classeur = new XSSFWorkbook();
    private final CellStyle entete = classeur.createCellStyle();
    private final CellStyle montant = classeur.createCellStyle();
    private final CellStyle date = classeur.createCellStyle();
    private final CellStyle dateHeure = classeur.createCellStyle();

    public ClasseurExcel() {
        Font gras = classeur.createFont();
        gras.setBold(true);
        entete.setFont(gras);
        entete.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        entete.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        DataFormat formats = classeur.createDataFormat();
        montant.setDataFormat(formats.getFormat("#,##0.00"));
        date.setDataFormat(formats.getFormat("dd/mm/yyyy"));
        dateHeure.setDataFormat(formats.getFormat("dd/mm/yyyy hh:mm"));
    }

    /** Feuille « libellé / valeur ». */
    public ClasseurExcel fiche(String nom, Map<String, Object> valeurs) {
        Sheet feuille = classeur.createSheet(nom);
        int r = 0;
        for (Map.Entry<String, Object> e : valeurs.entrySet()) {
            Row ligne = feuille.createRow(r++);
            Cell titre = ligne.createCell(0);
            titre.setCellValue(e.getKey());
            titre.setCellStyle(entete);
            ecrire(ligne.createCell(1), e.getValue());
        }
        feuille.setColumnWidth(0, 32 * 256);
        feuille.setColumnWidth(1, 80 * 256);
        return this;
    }

    /** Feuille en tableau : en-tête figé et filtrable, une ligne par élément. */
    public <T> ClasseurExcel feuille(String nom, List<Colonne<T>> colonnes, Collection<T> elements) {
        Sheet feuille = classeur.createSheet(nom);
        int[] largeurs = new int[colonnes.size()];
        Row titres = feuille.createRow(0);
        for (int c = 0; c < colonnes.size(); c++) {
            Cell cellule = titres.createCell(c);
            cellule.setCellValue(colonnes.get(c).titre());
            cellule.setCellStyle(entete);
            largeurs[c] = colonnes.get(c).titre().length() + 4;
        }
        int r = 1;
        for (T element : elements) {
            Row ligne = feuille.createRow(r++);
            for (int c = 0; c < colonnes.size(); c++) {
                Object valeur = colonnes.get(c).valeur().apply(element);
                ecrire(ligne.createCell(c), valeur);
                int longueur = valeur instanceof LocalDateTime ? 16 : valeur == null ? 0 : valeur.toString().length();
                largeurs[c] = Math.max(largeurs[c], longueur + 2);
            }
        }
        for (int c = 0; c < largeurs.length; c++) {
            feuille.setColumnWidth(c, Math.min(Math.max(largeurs[c], LARGEUR_MIN), LARGEUR_MAX) * 256);
        }
        feuille.createFreezePane(0, 1);
        feuille.setAutoFilter(new CellRangeAddress(0, Math.max(r - 1, 0), 0, colonnes.size() - 1));
        return this;
    }

    private void ecrire(Cell cellule, Object valeur) {
        switch (valeur) {
            case null -> { }
            case Integer n -> cellule.setCellValue(n);
            case Long n -> cellule.setCellValue(n);
            case Number n -> {
                cellule.setCellValue(n.doubleValue());
                cellule.setCellStyle(montant);
            }
            case LocalDateTime d -> {
                cellule.setCellValue(d);
                cellule.setCellStyle(dateHeure);
            }
            case LocalDate d -> {
                cellule.setCellValue(d);
                cellule.setCellStyle(date);
            }
            case Boolean b -> cellule.setCellValue(b ? "Oui" : "Non");
            default -> {
                String texte = valeur.toString();
                cellule.setCellValue(texte.length() > TEXTE_MAX ? texte.substring(0, TEXTE_MAX) : texte);
            }
        }
    }

    public byte[] octets() {
        try (classeur; ByteArrayOutputStream sortie = new ByteArrayOutputStream()) {
            classeur.write(sortie);
            return sortie.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Écriture du fichier Excel impossible", e);
        }
    }
}
