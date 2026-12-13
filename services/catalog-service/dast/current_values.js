// ZAP "httpsender" script: fills in values that must be right at the moment a request is sent.
// - If-Match: the resource's current ETag. A fixed one is stale after the first successful write,
//   and every later attack would stop at 412.
// - "dast-unique" in a body: a new value per request, or creates would stop at 409.
// Placeholders come from prepare.py. An attack on one of these fields overwrites it and is sent as is.
var HttpMessage = Java.type("org.parosproxy.paros.network.HttpMessage");
var URI = Java.type("org.apache.commons.httpclient.URI");
var AtomicLong = Java.type("java.util.concurrent.atomic.AtomicLong");
var counter = new AtomicLong();

var ACTION = /\/(activate|discontinue|reactivate|deprecate)$/;

function sendingRequest(msg, initiator, helper) {
  var header = msg.getRequestHeader();

  // Also matches real ETags: ZAP builds attacks from recorded requests, which hold an older one.
  if (/^"(dast-etag|\d+)"$/.test(String(header.getHeader("If-Match")))) {
    var uri = header.getURI();
    var resource = String(uri.getEscapedPath()).replace(ACTION, "");
    var read = new HttpMessage(new URI("http://" + uri.getHost() + ":" + uri.getPort() + resource, true));
    read.getRequestHeader().setHeader("User-Agent", "dast-setup");
    helper.getHttpSender().sendAndReceive(read);
    var etag = read.getResponseHeader().getHeader("ETag");
    if (etag != null) {
      header.setHeader("If-Match", etag);
    }
  }

  var body = String(msg.getRequestBody().toString());
  if (/dast[-_]unique/i.test(body)) {
    var n = counter.incrementAndGet();
    msg.setRequestBody(body.replace(/dast([-_])unique/gi, function (match, separator) {
      return match + separator + n;
    }));
    header.setContentLength(msg.getRequestBody().length());
  }
}

function responseReceived(msg, initiator, helper) {}
