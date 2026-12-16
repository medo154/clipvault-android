/**
 * ClipVault Google Apps Script Web App Bridge
 *
 * Setup:
 * 1. Go to https://script.google.com -> New project -> paste this code.
 * 2. Project Settings -> Script Properties -> Add property:
 *      CLIPVAULT_TOKEN = <your-long-random-secret-token>
 * 3. Deploy -> New deployment -> Web app:
 *      - Execute as: Me
 *      - Who has access: Anyone (requests without CLIPVAULT_TOKEN are rejected)
 * 4. Copy the Web App URL (https://script.google.com/macros/s/.../exec) and token
 *    into ClipVault Settings on your Pixel 6.
 */

const ROOT_FOLDER_NAME = "ClipVault";
const IMAGES_FOLDER_NAME = "Images";
const ENABLE_GEMINI_DOC_MIRROR = true; // Creates ClipVault/YYYY-MM_Gemini Google Doc for Gemini @Google Drive
const MAX_TRACKED_KEYS = 500;

function doPost(e) {
  try {
    if (!e || !e.postData || !e.postData.contents) {
      return jsonResponse({ ok: false, error: "Empty request body" });
    }

    const payload = JSON.parse(e.postData.contents);
    const expectedToken = PropertiesService.getScriptProperties().getProperty("CLIPVAULT_TOKEN");
    if (!expectedToken || payload.token !== expectedToken) {
      return jsonResponse({ ok: false, error: "Unauthorized" });
    }

    const idempotencyKey = String(payload.idempotencyKey || "").trim();
    const partitionMonth = String(payload.partitionMonth || "").trim();
    if (!idempotencyKey || !/^\d{4}-\d{2}$/.test(partitionMonth)) {
      return jsonResponse({ ok: false, error: "Invalid idempotencyKey or partitionMonth" });
    }

    const lock = LockService.getScriptLock();
    lock.waitLock(25000);

    try {
      const seenResult = getSeenIdempotencyResult(idempotencyKey);
      if (seenResult) {
        return jsonResponse(seenResult);
      }

      const rootFolder = getOrCreateFolder(DriveApp.getRootFolder(), ROOT_FOLDER_NAME);
      const mdFileName = partitionMonth + ".md";
      const mdFile = getOrCreateMarkdownFile(rootFolder, mdFileName, partitionMonth);

      const category = String(payload.category || "NOTE");
      const timestampIso = String(payload.timestampIso || new Date().toISOString());
      const sourceApp = payload.sourceApp ? String(payload.sourceApp) : null;
      const type = String(payload.type || "TEXT");

      let driveFileId = mdFile.getId();
      let driveUrl = mdFile.getUrl();
      let imageMarkdownLine = "";

      if (type === "IMAGE" && payload.imageBase64) {
        const imagesRoot = getOrCreateFolder(rootFolder, IMAGES_FOLDER_NAME);
        const monthImagesFolder = getOrCreateFolder(imagesRoot, partitionMonth);
        const imageBytes = Utilities.base64Decode(String(payload.imageBase64));
        const imageName = sanitizeFileName(String(payload.imageFileName || ("clip_" + idempotencyKey + ".webp")));
        const blob = Utilities.newBlob(imageBytes, "image/webp", imageName);
        const uploadedImage = monthImagesFolder.createFile(blob);
        driveFileId = uploadedImage.getId();
        driveUrl = uploadedImage.getUrl();
        imageMarkdownLine = "\n- **Image:** [" + imageName + "](" + driveUrl + ")\n";
      }

      const entryBlock = buildMarkdownEntry({
        timestampIso: timestampIso,
        category: category,
        sourceApp: sourceApp,
        idempotencyKey: idempotencyKey,
        textContent: payload.textContent ? String(payload.textContent) : "",
        imageMarkdownLine: imageMarkdownLine
      });

      const currentMd = mdFile.getBlob().getDataAsString("UTF-8");
      mdFile.setContent(currentMd + "\n" + entryBlock);

      if (ENABLE_GEMINI_DOC_MIRROR) {
        appendToCompanionGoogleDoc(rootFolder, partitionMonth + "_Gemini", entryBlock);
      }

      const successObj = {
        ok: true,
        duplicate: false,
        fileId: driveFileId,
        fileUrl: driveUrl
      };
      rememberIdempotencyResult(idempotencyKey, successObj);
      return jsonResponse(successObj);
    } finally {
      lock.releaseLock();
    }
  } catch (err) {
    return jsonResponse({ ok: false, error: String(err && err.message ? err.message : err) });
  }
}

function buildMarkdownEntry(opts) {
  var lines = [];
  lines.push("### [" + opts.timestampIso + "] " + opts.category);
  if (opts.sourceApp) {
    lines.push("- **Source:** `" + opts.sourceApp + "`");
  }
  lines.push("<!-- id:" + opts.idempotencyKey + " -->");
  if (opts.imageMarkdownLine) {
    lines.push(opts.imageMarkdownLine.trim());
  }
  if (opts.textContent) {
    lines.push("");
    lines.push(opts.textContent);
  }
  lines.push("");
  lines.push("---");
  return lines.join("\n") + "\n";
}

function getOrCreateFolder(parent, name) {
  const iter = parent.getFoldersByName(name);
  if (iter.hasNext()) return iter.next();
  return parent.createFolder(name);
}

function getOrCreateMarkdownFile(folder, fileName, partitionMonth) {
  const iter = folder.getFilesByName(fileName);
  if (iter.hasNext()) return iter.next();
  const header = "# ClipVault — " + partitionMonth + "\n\n";
  return folder.createFile(fileName, header, "text/markdown");
}

function appendToCompanionGoogleDoc(folder, docName, textBlock) {
  const iter = folder.getFilesByName(docName);
  var doc;
  if (iter.hasNext()) {
    doc = DocumentApp.openById(iter.next().getId());
  } else {
    doc = DocumentApp.create(docName);
    const createdFile = DriveApp.getFileById(doc.getId());
    createdFile.moveTo(folder);
    doc.getBody().appendParagraph("ClipVault Archive — " + docName);
  }
  doc.getBody().appendParagraph(textBlock);
  doc.saveAndClose();
}

function sanitizeFileName(name) {
  return name.replace(/[^A-Za-z0-9._-]/g, "_");
}

function getSeenIdempotencyResult(key) {
  const props = PropertiesService.getScriptProperties();
  const raw = props.getProperty("SEEN_" + key);
  if (!raw) return null;
  try {
    const parsed = JSON.parse(raw);
    parsed.duplicate = true;
    return parsed;
  } catch (_) {
    return { ok: true, duplicate: true };
  }
}

function rememberIdempotencyResult(key, resultObj) {
  const props = PropertiesService.getScriptProperties();
  props.setProperty("SEEN_" + key, JSON.stringify({
    ok: true,
    fileId: resultObj.fileId,
    fileUrl: resultObj.fileUrl
  }));

  const indexRaw = props.getProperty("SEEN_INDEX") || "[]";
  var list = [];
  try {
    list = JSON.parse(indexRaw);
  } catch (_) {
    list = [];
  }
  list.push(key);
  while (list.length > MAX_TRACKED_KEYS) {
    const oldest = list.shift();
    if (oldest) props.deleteProperty("SEEN_" + oldest);
  }
  props.setProperty("SEEN_INDEX", JSON.stringify(list));
}

function jsonResponse(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
