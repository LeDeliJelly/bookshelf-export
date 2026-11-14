package local.yul.bookshelfexport;
import java.io.*;
import javax.xml.parsers.*;
import org.w3c.dom.Document;
import org.xml.sax.*;
final class Xml {
  static Document parse(byte[] data) throws Exception {
    String s = new String(data, "UTF-8");
    if (s.toUpperCase(java.util.Locale.ROOT).contains("<!DOCTYPE")
        || s.toUpperCase(java.util.Locale.ROOT).contains("<!ENTITY"))
      throw new IOException("Unexpected XML document type");
    DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
    f.setNamespaceAware(true);
    f.setExpandEntityReferences(false);
    for (String feature : new String[] {"http://xml.org/sax/features/external-general-entities",
             "http://xml.org/sax/features/external-parameter-entities"})
      try {
        f.setFeature(feature, false);
      } catch (ParserConfigurationException ignored) {
      }
    DocumentBuilder b = f.newDocumentBuilder();
    b.setEntityResolver(new EntityResolver() {
      public InputSource resolveEntity(String publicId, String systemId) throws SAXException {
        throw new SAXException("External XML entities are disabled");
      }
    });
    return b.parse(new ByteArrayInputStream(data));
  }
}
