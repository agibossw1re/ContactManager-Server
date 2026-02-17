import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;

public class ContactManagerWithPhotos {
    // Enhanced data structure to store contacts with photos
    private static class Contact {
        String phoneNumber;
        String photoPath;  // Path to the stored photo (if any)
        
        public Contact(String phoneNumber, String photoPath) {
            this.phoneNumber = phoneNumber;
            this.photoPath = photoPath;
        }
    }
    
    // Map to store contacts (name -> Contact object)
    private static Map<String, Contact> contacts = new HashMap<>();
    
    // Directory to store photos
    private static final String PHOTO_DIR = "photos";
    
    // Boundary marker for multipart forms
    private static String boundary = null;
    
    // Port the server will run on
    private static final int PORT = 8080;
    
    public static void main(String[] args) throws IOException {
        // Create photos directory if it doesn't exist
        File photoDir = new File(PHOTO_DIR);
        System.out.println("Photo directory absolute path: " + photoDir.getAbsolutePath());
        if (!photoDir.exists()) {
            photoDir.mkdir();
        }
        
        // Create an HTTP server
        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
        
        // Create context handlers for different paths
        server.createContext("/", new MainHandler());
        server.createContext("/add", new AddContactHandler());
        server.createContext("/addPhoto", new AddPhotoHandler());
        server.createContext("/search", new SearchContactHandler());
        server.createContext("/delete", new DeleteContactHandler());
        server.createContext("/photos", new PhotoHandler());
        
        // Set up thread pool for handling requests
        server.setExecutor(Executors.newFixedThreadPool(10));
        
        // Start the server
        server.start();
        
        System.out.println("Server is running on port " + PORT);
    }
    
    // Parse query parameters from a URI
    private static Map<String, String> parseQueryParams(URI uri) {
        Map<String, String> queryParams = new HashMap<>();
        String query = uri.getQuery();
        
        if (query != null && !query.isEmpty()) {
            String[] pairs = query.split("&");
            for (String pair : pairs) {
                int idx = pair.indexOf("=");
                if (idx > 0) {
                    String key = pair.substring(0, idx);
                    String value = pair.substring(idx + 1);
                    try {
                        value = URLDecoder.decode(value, "UTF-8");
                    } catch (UnsupportedEncodingException e) {
                        // Fall back to undecoded value
                    }
                    queryParams.put(key, value);
                }
            }
        }
        
        return queryParams;
    }
    
    // Main handler for the root path "/"
    static class MainHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            // Check if this is a conditional GET request
            String etag = "\"" + contacts.hashCode() + "\"";
            String ifNoneMatch = exchange.getRequestHeaders().getFirst("If-None-Match");
            
            if (ifNoneMatch != null && ifNoneMatch.equals(etag)) {
                // Content has not changed, return 304 Not Modified
                exchange.sendResponseHeaders(304, -1);
                return;
            }
            
            // Set response headers
            exchange.getResponseHeaders().set("Content-Type", "text/html");
            exchange.getResponseHeaders().set("ETag", etag);
            exchange.getResponseHeaders().set("Cache-Control", "max-age=60");  // Cache for 60 seconds
            
            // Generate HTML for the main page
            StringBuilder response = new StringBuilder();
            response.append("<!DOCTYPE html>");
            response.append("<html>");
            response.append("<head>");
            response.append("<title>Contact Manager</title>");
            response.append("<style>");
            response.append("body { font-family: Arial, sans-serif; margin: 20px; }");
            response.append("form { margin-bottom: 20px; padding: 10px; border: 1px solid #ddd; }");
            response.append("input, button { margin: 5px; padding: 5px; }");
            response.append(".contact { border-bottom: 1px solid #eee; padding: 10px; margin-bottom: 15px; }");
            response.append(".contact img { max-width: 1000px; max-height: 1000px; }");
            response.append(".photo-container { margin: 10px 0; text-align: center; }");
            response.append(".photo-container img { ");
            response.append("    max-width: 1500px; ");
            response.append("    max-height: 1500px; ");
            response.append("    border: 1px solid #ddd; ");
            response.append("    padding: 3px; ");
            response.append("    background-color: #fff;");
            response.append("    box-shadow: 0 1px 3px rgba(0,0,0,0.1);");
            response.append("    display: inline-block;");
            response.append("}");
            response.append(".photo-container img.loading {");
            response.append("    opacity: 0.5;");
            response.append("    filter: blur(1px);");
            response.append("}");
            response.append("</style>");
            response.append("</head>");
            response.append("<body>");
            response.append("<h1>Contact Manager</h1>");
            
            
            // Add new contact form
            response.append("<h2>Add New Contact</h2>");
            response.append("<form method=\"GET\" action=\"/add\">");
            response.append("Name: <input type=\"text\" name=\"name\" required><br>");
            response.append("Phone: <input type=\"text\" name=\"phone\" required><br>");
            response.append("<input type=\"submit\" value=\"Add Contact\">");
            response.append("</form>");
            
            // Add photo form (using POST and multipart encoding)
            response.append("<h2>Add Photo to Contact</h2>");
            response.append("<form method=\"POST\" action=\"/addPhoto\" enctype=\"multipart/form-data\">");
            response.append("Name: <select name=\"name\" required>");
            for (String name : contacts.keySet()) {
                response.append("<option value=\"").append(name).append("\">").append(name).append("</option>");
            }
            response.append("</select><br>");
            response.append("Photo: <input type=\"file\" name=\"photo\" accept=\"image/*\" required><br>");
            response.append("<input type=\"submit\" value=\"Upload Photo\">");
            response.append("</form>");
            
            // Search contact form
            response.append("<h2>Search Contact</h2>");
            response.append("<form method=\"GET\" action=\"/search\">");
            response.append("Name: <input type=\"text\" name=\"name\" required><br>");
            response.append("<input type=\"submit\" value=\"Search\">");
            response.append("</form>");
            
            // Display all contacts
            response.append("<h2>Contact List</h2>");
            for (Map.Entry<String, Contact> entry : contacts.entrySet()) {
                String name = entry.getKey();
                Contact contact = entry.getValue();
                
                response.append("<div class=\"contact\">");
                response.append("<h3>").append(name).append("</h3>");
                response.append("<p>Phone: ").append(contact.phoneNumber).append("</p>");
                
                // Display photo if available
                if (contact.photoPath != null && !contact.photoPath.isEmpty()) {
                    String photoUrl = "/photos/" + URLEncoder.encode(contact.photoPath, "UTF-8");
                    response.append("<div class=\"photo-container\">");
                    response.append("<img src=\"").append(photoUrl).append("\" alt=\"Contact photo\" ");
                    response.append("onerror=\"this.onerror=null; this.src='data:image/svg+xml,%3Csvg xmlns=%22http://www.w3.org/2000/svg%22 width=%22100%22 height=%22100%22 viewBox=%220 0 100 100%22%3E%3Crect fill=%22%23ddd%22 width=%22100%22 height=%22100%22/%3E%3Ctext fill=%22%23888%22 font-family=%22Arial%22 font-size=%2220%22 x=%2250%22 y=%2250%22 text-anchor=%22middle%22 dominant-baseline=%22middle%22%3ENo Image%3C/text%3E%3C/svg%3E';\"/>");
                    response.append("</div>");
                }
                
                response.append("<p><a href=\"/delete?name=").append(URLEncoder.encode(name, "UTF-8")).append("\">Delete Contact</a></p>");
                response.append("</div>");
            }
            
            response.append("</body>");
            response.append("</html>");
            
            // Send the response
            byte[] responseBytes = response.toString().getBytes();
            exchange.sendResponseHeaders(200, responseBytes.length);
            OutputStream os = exchange.getResponseBody();
            os.write(responseBytes);
            os.close();
        }
    }
    
    // Handler for adding contacts (GET method)
    static class AddContactHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            // Only accept GET requests
            if (!exchange.getRequestMethod().equals("GET")) {
                exchange.sendResponseHeaders(405, -1); // Method Not Allowed
                return;
            }
            
            // Parse query parameters
            Map<String, String> params = parseQueryParams(exchange.getRequestURI());
            
            // Check if required parameters are present
            if (params.containsKey("name") && params.containsKey("phone")) {
                String name = params.get("name");
                String phone = params.get("phone");
                
                // Add the contact (without a photo initially)
                contacts.put(name, new Contact(phone, null));
                
                // Redirect back to the main page
                exchange.getResponseHeaders().set("Location", "/");
                exchange.sendResponseHeaders(302, -1);
            } else {
                // Bad request if parameters are missing
                String errorMessage = "<html><body><h1>Error: Missing required parameters</h1></body></html>";
                exchange.sendResponseHeaders(400, errorMessage.length());
                OutputStream os = exchange.getResponseBody();
                os.write(errorMessage.getBytes());
                os.close();
            }
        }
    }
    
    // Handler for adding photos to contacts (POST method with multipart form data)
    static class AddPhotoHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            // Only accept POST requests
            if (!exchange.getRequestMethod().equals("POST")) {
                exchange.sendResponseHeaders(405, -1); // Method Not Allowed
                return;
            }
            
            // Get content type and check if it's multipart form data
            String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            if (contentType == null || !contentType.startsWith("multipart/form-data")) {
                String errorMessage = "<html><body><h1>Error: Content type must be multipart/form-data</h1></body></html>";
                exchange.sendResponseHeaders(400, errorMessage.length());
                OutputStream os = exchange.getResponseBody();
                os.write(errorMessage.getBytes());
                os.close();
                return;
            }
            
            // Extract boundary from content type
            int boundaryIndex = contentType.indexOf("boundary=");
            if (boundaryIndex == -1) {
                String errorMessage = "<html><body><h1>Error: No boundary in multipart/form-data</h1></body></html>";
                exchange.sendResponseHeaders(400, errorMessage.length());
                OutputStream os = exchange.getResponseBody();
                os.write(errorMessage.getBytes());
                os.close();
                return;
            }
            
            String boundary = contentType.substring(boundaryIndex + 9);
            // Remove quotes if present
            if (boundary.startsWith("\"") && boundary.endsWith("\"")) {
                boundary = boundary.substring(1, boundary.length() - 1);
            }
            
            // Prepare boundary markers
            String boundaryLine = "--" + boundary;
            String endBoundary = boundaryLine + "--";
            
            // Read the entire request body
            InputStream is = exchange.getRequestBody();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int bytesRead;
            while ((bytesRead = is.read(buffer)) != -1) {
                baos.write(buffer, 0, bytesRead);
            }
            byte[] data = baos.toByteArray();
            
            // Parse the multipart form data using a more robust approach
            String name = null;
            String fileName = null;
            String fileContentType = null;
            byte[] photoData = null;
            
            // Convert to string for parsing - this is not ideal for binary data but helps with headers
            String content = new String(data, StandardCharsets.ISO_8859_1);
            String[] parts = content.split(boundaryLine);
            
            for (int i = 1; i < parts.length; i++) {  // Skip first (empty) part
                String part = parts[i];
                
                // Skip end boundary marker
                if (part.startsWith("--")) continue;
                
                // Find the end of headers (double newline)
                int headersEnd = part.indexOf("\r\n\r\n");
                if (headersEnd == -1) continue;
                
                String headers = part.substring(0, headersEnd);
                String body = part.substring(headersEnd + 4, part.length() - 2); // -2 to remove trailing \r\n
                
                // Parse headers to determine content type and name
                if (headers.contains("name=\"name\"")) {
                    name = body;
                } else if (headers.contains("name=\"photo\"")) {
                    // Extract filename
                    int filenameStart = headers.indexOf("filename=\"");
                    if (filenameStart != -1) {
                        filenameStart += 10;
                        int filenameEnd = headers.indexOf("\"", filenameStart);
                        if (filenameEnd > filenameStart) {
                            fileName = headers.substring(filenameStart, filenameEnd);
                            
                            // Extract content type
                            int contentTypeStart = headers.indexOf("Content-Type:");
                            if (contentTypeStart != -1) {
                                contentTypeStart += 13; // Length of "Content-Type:"
                                int contentTypeEnd = headers.indexOf("\r\n", contentTypeStart);
                                if (contentTypeEnd > contentTypeStart) {
                                    fileContentType = headers.substring(contentTypeStart, contentTypeEnd).trim();
                                }
                            }
                            
                            // Extract binary data properly - convert part back to bytes
                            // Use the original byte array, with correct offsets
                            int startOffset = content.indexOf(part) + headersEnd + 4;
                            int endOffset = content.indexOf(part) + part.length() - 2; // -2 for trailing \r\n
                            
                            if (endOffset > startOffset) {
                                photoData = new byte[endOffset - startOffset];
                                System.arraycopy(data, startOffset, photoData, 0, photoData.length);
                            }
                        }
                    }
                }
            }
            
            // Debug output
            System.out.println("Name: " + name);
            System.out.println("Filename: " + fileName);
            System.out.println("Content-Type: " + fileContentType);
            System.out.println("Photo data size: " + (photoData != null ? photoData.length : "null"));
            
            // Check if we have all required data
            if (name == null || photoData == null || fileName == null) {
                String errorMessage = "<html><body><h1>Error: Missing required form data</h1></body></html>";
                exchange.sendResponseHeaders(400, errorMessage.length());
                OutputStream os = exchange.getResponseBody();
                os.write(errorMessage.getBytes());
                os.close();
                return;
            }
            
            // Check if the contact exists
            if (!contacts.containsKey(name)) {
                String errorMessage = "<html><body><h1>Error: Contact not found</h1></body></html>";
                exchange.sendResponseHeaders(404, errorMessage.length());
                OutputStream os = exchange.getResponseBody();
                os.write(errorMessage.getBytes());
                os.close();
                return;
            }
            
            // Generate a unique file name to prevent collisions
            String uniqueFileName = UUID.randomUUID().toString() + "_" + fileName;
            String filePath = PHOTO_DIR + "/" + uniqueFileName;
            
            // Save the photo
            try (FileOutputStream fos = new FileOutputStream(filePath)) {
                fos.write(photoData);
            }
            
            // Update the contact with the photo path
            Contact contact = contacts.get(name);
            contact.photoPath = uniqueFileName;
            
            // Redirect back to the main page
            exchange.getResponseHeaders().set("Location", "/");
            exchange.sendResponseHeaders(302, -1);
        }
    }
    
    // Handler for searching contacts
    static class SearchContactHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            // Parse query parameters
            Map<String, String> params = parseQueryParams(exchange.getRequestURI());
            
            // Set response headers
            exchange.getResponseHeaders().set("Content-Type", "text/html");
            
            StringBuilder response = new StringBuilder();
            response.append("<!DOCTYPE html>");
            response.append("<html>");
            response.append("<head>");
            response.append("<title>Search Results</title>");
            response.append("<style>");
            response.append("body { font-family: Arial, sans-serif; margin: 20px; }");
            response.append(".contact { border-bottom: 1px solid #eee; padding: 5px; }");
            response.append(".contact img { max-width: 100px; max-height: 100px; }");
            response.append("</style>");
            response.append("</head>");
            response.append("<body>");
            response.append("<h1>Search Results</h1>");
            
            // Check if search parameter is present
            if (params.containsKey("name")) {
                String searchName = params.get("name").toLowerCase();
                boolean found = false;
                
                for (Map.Entry<String, Contact> entry : contacts.entrySet()) {
                    String name = entry.getKey();
                    Contact contact = entry.getValue();
                    
                    if (name.toLowerCase().contains(searchName)) {
                        found = true;
                        
                        response.append("<div class=\"contact\">");
                        response.append("<h3>").append(name).append("</h3>");
                        response.append("<p>Phone: ").append(contact.phoneNumber).append("</p>");
                        
                        // Display photo if available
                        if (contact.photoPath != null && !contact.photoPath.isEmpty()) {
                            response.append("<img src=\"/photos/").append(contact.photoPath).append("\" alt=\"Contact photo\">");
                        }
                        
                        response.append("</div>");
                    }
                }
                
                if (!found) {
                    response.append("<p>No contacts found</p>");
                }
            } else {
                response.append("<p>Error: Name parameter is required</p>");
            }
            
            response.append("<p><a href=\"/\">Back to Contact List</a></p>");
            response.append("</body>");
            response.append("</html>");
            
            // Add Vary header for content negotiation
            exchange.getResponseHeaders().add("Vary", "Accept");
            
            // Check if client accepts JSON
            String acceptHeader = exchange.getRequestHeaders().getFirst("Accept");
            if (acceptHeader != null && acceptHeader.contains("application/json")) {
                // Return JSON response instead
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                
                StringBuilder jsonResponse = new StringBuilder();
                jsonResponse.append("{\"contacts\":[");
                
                boolean found = false;
                boolean first = true;
                
                if (params.containsKey("name")) {
                    String searchName = params.get("name").toLowerCase();
                    
                    for (Map.Entry<String, Contact> entry : contacts.entrySet()) {
                        String name = entry.getKey();
                        Contact contact = entry.getValue();
                        
                        if (name.toLowerCase().contains(searchName)) {
                            found = true;
                            
                            if (!first) {
                                jsonResponse.append(",");
                            }
                            first = false;
                            
                            jsonResponse.append("{");
                            jsonResponse.append("\"name\":\"").append(name).append("\",");
                            jsonResponse.append("\"phone\":\"").append(contact.phoneNumber).append("\",");
                            
                            if (contact.photoPath != null && !contact.photoPath.isEmpty()) {
                                jsonResponse.append("\"photo\":\"/photos/").append(contact.photoPath).append("\"");
                            } else {
                                jsonResponse.append("\"photo\":null");
                            }
                            
                            jsonResponse.append("}");
                        }
                    }
                }
                
                jsonResponse.append("]}");
                
                byte[] responseBytes = jsonResponse.toString().getBytes();
                exchange.sendResponseHeaders(200, responseBytes.length);
                OutputStream os = exchange.getResponseBody();
                os.write(responseBytes);
                os.close();
                return;
            }
            
            // Send HTML response
            byte[] responseBytes = response.toString().getBytes();
            exchange.sendResponseHeaders(200, responseBytes.length);
            OutputStream os = exchange.getResponseBody();
            os.write(responseBytes);
            os.close();
        }
    }
    
    // Handler for deleting contacts
    static class DeleteContactHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            // Parse query parameters
            Map<String, String> params = parseQueryParams(exchange.getRequestURI());
            
            // Check if name parameter is present
            if (params.containsKey("name")) {
                String name = params.get("name");
                
                // Check if contact exists
                if (contacts.containsKey(name)) {
                    // Get the contact
                    Contact contact = contacts.get(name);
                    
                    // Delete photo file if it exists
                    if (contact.photoPath != null && !contact.photoPath.isEmpty()) {
                        try {
                            Files.deleteIfExists(Paths.get(PHOTO_DIR, contact.photoPath));
                        } catch (IOException e) {
                            // Log error but continue
                            System.err.println("Failed to delete photo: " + e.getMessage());
                        }
                    }
                    
                    // Remove the contact
                    contacts.remove(name);
                    
                    // Redirect back to the main page
                    exchange.getResponseHeaders().set("Location", "/");
                    exchange.sendResponseHeaders(302, -1);
                } else {
                    // Not found if contact doesn't exist
                    String errorMessage = "<html><body><h1>Error: Contact not found</h1></body></html>";
                    exchange.sendResponseHeaders(404, errorMessage.length());
                    OutputStream os = exchange.getResponseBody();
                    os.write(errorMessage.getBytes());
                    os.close();
                }
            } else {
                // Bad request if parameter is missing
                String errorMessage = "<html><body><h1>Error: Name parameter is required</h1></body></html>";
                exchange.sendResponseHeaders(400, errorMessage.length());
                OutputStream os = exchange.getResponseBody();
                os.write(errorMessage.getBytes());
                os.close();
            }
        }
    }
    
    // Handler for serving photos
    static class PhotoHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            // Get the requested photo file name
            String path = exchange.getRequestURI().getPath();
            String fileName = path.substring("/photos/".length());
            
            // Validate file name (prevent directory traversal attacks)
            if (fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
                exchange.sendResponseHeaders(403, -1); // Forbidden
                return;
            }
            
            File photoFile = new File(PHOTO_DIR, fileName);
            System.out.println("Serving photo: " + photoFile.getAbsolutePath());
            System.out.println("File exists: " + photoFile.exists());
            
            // Check if file exists
            if (!photoFile.exists() || !photoFile.isFile()) {
                exchange.sendResponseHeaders(404, -1); // Not Found
                return;
            }
            
            // Determine content type based on file extension
            String contentType = "application/octet-stream";
            fileName = fileName.toLowerCase();
            if (fileName.endsWith(".jpg") || fileName.endsWith(".jpeg")) {
                contentType = "image/jpeg";
            } else if (fileName.endsWith(".png")) {
                contentType = "image/png";
            } else if (fileName.endsWith(".gif")) {
                contentType = "image/gif";
            } else if (fileName.endsWith(".bmp")) {
                contentType = "image/bmp";
            } else if (fileName.endsWith(".webp")) {
                contentType = "image/webp";
            } else if (fileName.endsWith(".svg")) {
                contentType = "image/svg+xml";
            }
            
            System.out.println("Content type: " + contentType);
            
            // Add caching headers
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.getResponseHeaders().set("Cache-Control", "max-age=86400"); // Cache for 1 day
            
            // Calculate ETag based on last modified time and file size
            String etag = "\"" + photoFile.lastModified() + "-" + photoFile.length() + "\"";
            exchange.getResponseHeaders().set("ETag", etag);
    
            // Check if client sent If-None-Match header
            String ifNoneMatch = exchange.getRequestHeaders().getFirst("If-None-Match");
            if (ifNoneMatch != null && ifNoneMatch.equals(etag)) {
                exchange.sendResponseHeaders(304, -1); // Not Modified
                return;
            }
            
            // Send the file
            byte[] fileData = Files.readAllBytes(photoFile.toPath());
            exchange.sendResponseHeaders(200, fileData.length);
            OutputStream os = exchange.getResponseBody();
            os.write(fileData);
            os.close();
        }
    }
}